package dev.counterpost.ledger;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Journal;
import dev.counterpost.domain.Rejection;
import dev.counterpost.web.ApiException;
import dev.counterpost.web.Ids;
import dev.counterpost.web.SqlStates;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Writes journals to the append-only ledger and reads them back. */
@Repository
public class Ledger {

    private final JdbcClient jdbc;
    private final Accounts accounts;
    private final MeterRegistry metrics;

    Ledger(JdbcClient jdbc, Accounts accounts, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.metrics = metrics;
    }

    /** Writes a journal. The caller must hold the locks of all its accounts. */
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedTransaction post(Posting posting) {
        try {
            PostedTransaction posted = insert(posting);
            count(posting.journal().kind());
            return posted;
        } catch (DataAccessException e) {
            if (SqlStates.NUMERIC_OVERFLOW.equals(SqlStates.of(e)) || SqlStates.violates(e, "account_balance_limit")) {
                throw new Rejection(
                        Rejection.Code.BALANCE_LIMIT_EXCEEDED, "A balance would exceed what the ledger can store.");
            }
            throw e;
        }
    }

    /** Counts committed transactions only. */
    private void count(Journal.Kind kind) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                metrics.counter("counterpost.ledger.transactions", "kind", kind.name())
                        .increment();
            }
        });
    }

    private PostedTransaction insert(Posting posting) {
        Journal journal = posting.journal();
        String id = Ids.next("txn");
        String currency = journal.lines().getFirst().amount().currency().getCurrencyCode();
        Instant postedAt = posting.at() != null ? posting.at() : accounts.nextTime(journal.accounts());
        jdbc.sql("""
                        insert into ledger_transaction (id, kind, currency, reference, reverses, payment_id, posted_at)
                        values (:id, :kind, :currency, :reference, :reverses, :payment, :postedAt)
                        """)
                .param("id", id)
                .param("kind", journal.kind().name())
                .param("currency", currency)
                .param("reference", posting.reference())
                .param("reverses", posting.reverses())
                .param("payment", posting.paymentId())
                .param("postedAt", postedAt.atOffset(ZoneOffset.UTC))
                .update();

        List<PostedTransaction.Entry> entries = journal.lines().stream()
                .map(line -> jdbc.sql("""
                                insert into ledger_entry (transaction_id, account_id, currency, amount)
                                values (:transaction, :account, :currency, :amount)
                                returning id, account_id, amount, balance_after
                                """)
                        .param("transaction", id)
                        .param("account", line.account().value())
                        .param("currency", currency)
                        .param("amount", line.amount().minor())
                        .query((rs, row) -> entry(rs))
                        .single())
                .toList();
        return new PostedTransaction(
                id,
                journal.kind(),
                currency,
                posting.reference(),
                posting.reverses(),
                null,
                posting.paymentId(),
                postedAt,
                entries);
    }

    @Transactional(readOnly = true)
    public PostedTransaction get(String id) {
        // The header first: once it is visible, its entries are as well.
        return jdbc.sql("""
                        select t.id, t.kind, t.currency, t.reference, t.reverses, r.id as reversed_by, t.payment_id,
                               t.posted_at
                          from ledger_transaction t left join ledger_transaction r on r.reverses = t.id
                         where t.id = :id
                        """)
                .param("id", id)
                .query((rs, row) -> new PostedTransaction(
                        rs.getString("id"),
                        Journal.Kind.valueOf(rs.getString("kind")),
                        rs.getString("currency"),
                        rs.getString("reference"),
                        rs.getString("reverses"),
                        rs.getString("reversed_by"),
                        rs.getString("payment_id"),
                        instant(rs, "posted_at"),
                        List.of()))
                .optional()
                .map(header -> header.withEntries(entries(id)))
                .orElseThrow(() -> ApiException.notFound("transaction", id));
    }

    private List<PostedTransaction.Entry> entries(String transactionId) {
        return jdbc.sql(
                        "select id, account_id, amount, balance_after from ledger_entry where transaction_id = :id order by id")
                .param("id", transactionId)
                .query((rs, row) -> entry(rs))
                .list();
    }

    /**
     * Entries of an account, newest first, with a sequence number below {@code before}.
     *
     * @param asOf only entries posted up to this time, or null for all
     */
    @Transactional
    public List<StatementEntry> statement(AccountId account, @Nullable Instant asOf, long before, int limit) {
        long end = asOf == null ? before : Math.min(before, firstAfter(account, asOf));
        return jdbc.sql("""
                        select e.account_seq, e.id, e.transaction_id, t.kind, t.reference, t.reverses, t.payment_id, e.amount, e.balance_after,
                               e.posted_at
                          from ledger_entry e join ledger_transaction t on t.id = e.transaction_id
                         where e.account_id = :account and e.account_seq < :before
                           and e.posted_at <= coalesce(:asOf, 'infinity'::timestamptz)
                         order by e.account_seq desc limit :limit
                        """)
                .param("account", account.value())
                .param("before", end)
                // An entry after that time may have been committed since the end was looked up.
                .param("asOf", asOf == null ? null : asOf.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("limit", limit)
                .query((rs, row) -> new StatementEntry(
                        rs.getLong("account_seq"),
                        rs.getLong("id"),
                        rs.getString("transaction_id"),
                        Journal.Kind.valueOf(rs.getString("kind")),
                        rs.getString("reference"),
                        rs.getString("reverses"),
                        rs.getString("payment_id"),
                        rs.getLong("amount"),
                        rs.getLong("balance_after"),
                        instant(rs, "posted_at")))
                .list();
    }

    /** The sequence number of the first entry after {@code asOf}. Closes the account, so the answer is final. */
    private long firstAfter(AccountId account, Instant asOf) {
        Instant at = accounts.requireClosedUntil(account, asOf);
        return jdbc.sql("""
                        select account_seq from ledger_entry
                         where account_id = :account and posted_at > :at
                         order by posted_at, account_seq limit 1
                        """)
                .param("account", account.value())
                .param("at", at.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .optional()
                .orElse(Long.MAX_VALUE);
    }

    /**
     * The posted balance at {@code asOf}. The caller must have closed the account until then, so that the answer is
     * final.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long postedAt(AccountId account, Instant asOf) {
        return jdbc.sql("""
                        select balance_after from ledger_entry
                         where account_id = :account and posted_at <= :asOf
                         order by posted_at desc, account_seq desc limit 1
                        """)
                .param("account", account.value())
                .param("asOf", asOf.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    private static PostedTransaction.Entry entry(ResultSet rs) throws SQLException {
        return new PostedTransaction.Entry(
                rs.getLong("id"), rs.getString("account_id"), rs.getLong("amount"), rs.getLong("balance_after"));
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
}
