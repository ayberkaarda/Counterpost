package dev.counterpost.ledger;

import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Journal;
import dev.counterpost.web.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Writes journals to the append-only ledger and reads them back. */
@Repository
public class Ledger {

    private final JdbcClient jdbc;

    Ledger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Writes a journal. The caller must hold the locks of all its accounts, because the posting time is taken here and
     * must not be earlier than any entry those accounts already have.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedTransaction post(Journal journal, String reference) {
        String id = Ids.next("txn");
        String currency = journal.lines().getFirst().amount().currency().getCurrencyCode();
        String[] accounts =
                journal.lines().stream().map(line -> line.account().value()).toArray(String[]::new);

        Instant postedAt = jdbc.sql("""
                        insert into ledger_transaction (id, kind, currency, reference, posted_at)
                        select :id, :kind, :currency, :reference, greatest(clock_timestamp(), max(last_posted_at))
                          from account where id = any (:accounts)
                        returning posted_at
                        """)
                .param("id", id)
                .param("kind", journal.kind().name())
                .param("currency", currency)
                .param("reference", reference)
                .param("accounts", accounts)
                .query((rs, row) -> instant(rs, "posted_at"))
                .single();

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
        return new PostedTransaction(id, journal.kind(), currency, reference, postedAt, entries);
    }

    @Transactional(readOnly = true)
    public PostedTransaction get(String id) {
        List<PostedTransaction.Entry> entries = jdbc.sql(
                        "select id, account_id, amount, balance_after from ledger_entry where transaction_id = :id order by id")
                .param("id", id)
                .query((rs, row) -> entry(rs))
                .list();
        return jdbc.sql("select id, kind, currency, reference, posted_at from ledger_transaction where id = :id")
                .param("id", id)
                .query((rs, row) -> new PostedTransaction(
                        rs.getString("id"),
                        Journal.Kind.valueOf(rs.getString("kind")),
                        rs.getString("currency"),
                        rs.getString("reference"),
                        instant(rs, "posted_at"),
                        entries))
                .optional()
                .orElseThrow(() -> ApiException.notFound("transaction", id));
    }

    /** Entries of an account, newest first, with a sequence number below {@code before}. */
    @Transactional(readOnly = true)
    public List<StatementEntry> statement(AccountId account, long before, int limit) {
        return jdbc.sql("""
                        select e.account_seq, e.id, e.transaction_id, t.kind, t.reference, e.amount, e.balance_after,
                               e.posted_at
                          from ledger_entry e join ledger_transaction t on t.id = e.transaction_id
                         where e.account_id = :account and e.account_seq < :before
                         order by e.account_seq desc limit :limit
                        """)
                .param("account", account.value())
                .param("before", before)
                .param("limit", limit)
                .query((rs, row) -> new StatementEntry(
                        rs.getLong("account_seq"),
                        rs.getLong("id"),
                        rs.getString("transaction_id"),
                        Journal.Kind.valueOf(rs.getString("kind")),
                        rs.getString("reference"),
                        rs.getLong("amount"),
                        rs.getLong("balance_after"),
                        instant(rs, "posted_at")))
                .list();
    }

    /**
     * The posted balance at {@code asOf}. The caller must hold at least a shared lock on the account, taken at a time
     * not before {@code asOf}. Then no writer can still add an entry at or before it, and the answer is final.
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
