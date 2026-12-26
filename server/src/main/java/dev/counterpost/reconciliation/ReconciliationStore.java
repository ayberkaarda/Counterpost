package dev.counterpost.reconciliation;

import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Reconciliation;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class ReconciliationStore {

    record Row(long seq, ReconciliationView view) {}

    private static final int BATCH = 1000;

    private static final String COLUMNS =
            "seq, id, day, covers_until, file_sha256, file_lines, matched, mismatches, created_at";

    private static final String MISMATCH_COLUMNS = "m.kind, m.line_id, m.transaction_id, m.account_id, "
            + "m.ledger_amount, m.ledger_currency, m.file_amount, m.file_currency";

    private final JdbcClient jdbc;
    private final JdbcTemplate batch;

    ReconciliationStore(JdbcClient jdbc, JdbcTemplate batch) {
        this.jdbc = jdbc;
        this.batch = batch;
    }

    /** What went through the settlement accounts, seen from outside: the opposite of their entries. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Reconciliation.LedgerMovement> movements(Instant from, Instant until) {
        return jdbc.sql("""
                        select e.transaction_id, -e.amount as amount, e.currency, c.account_id as customer
                          from account a
                          join ledger_entry e on e.account_id = a.id
                          join ledger_entry c on c.transaction_id = e.transaction_id and c.account_id <> e.account_id
                         where a.type = 'SYSTEM' and e.posted_at >= :from and e.posted_at <= :until
                         order by e.id
                        """)
                .param("from", from.atOffset(ZoneOffset.UTC))
                .param("until", until.atOffset(ZoneOffset.UTC))
                .query((rs, row) -> new Reconciliation.LedgerMovement(
                        rs.getString("transaction_id"),
                        new AccountId(rs.getString("customer")),
                        Money.of(rs.getLong("amount"), rs.getString("currency"))))
                .list();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void add(
            String id, LocalDate day, Instant coversUntil, String sha256, int fileLines, Reconciliation result) {
        jdbc.sql("""
                        insert into reconciliation
                               (id, day, covers_until, file_sha256, file_lines, matched, mismatches)
                        values (:id, :day, :until, :sha256, :lines, :matched, :mismatches)
                        """)
                .param("id", id)
                .param("day", day)
                .param("until", coversUntil.atOffset(ZoneOffset.UTC))
                .param("sha256", sha256)
                .param("lines", fileLines)
                .param("matched", result.matched())
                .param("mismatches", result.mismatches().size())
                .update();
        List<Object[]> rows = IntStream.range(0, result.mismatches().size())
                .mapToObj(i -> row(id, i, result.mismatches().get(i)))
                .toList();
        int[] types = {
            Types.VARCHAR,
            Types.INTEGER,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.BIGINT,
            Types.VARCHAR,
            Types.BIGINT,
            Types.VARCHAR
        };
        for (int from = 0; from < rows.size(); from += BATCH) {
            batch.batchUpdate("""
                            insert into reconciliation_mismatch
                                   (reconciliation_id, position, kind, line_id, transaction_id, account_id,
                                    ledger_amount, ledger_currency, file_amount, file_currency)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """, rows.subList(from, Math.min(from + BATCH, rows.size())), types);
        }
    }

    private static Object[] row(String id, int position, Reconciliation.Mismatch mismatch) {
        var ledger = mismatch.ledger();
        var line = mismatch.line();
        return new Object[] {
            id,
            position,
            mismatch.kind().name(),
            line == null ? null : line.lineId(),
            line == null ? ledger.transactionId() : line.transactionId(),
            mismatch.customer() == null ? null : mismatch.customer().value(),
            ledger == null ? null : ledger.amount().minor(),
            ledger == null ? null : ledger.amount().currency().getCurrencyCode(),
            line == null ? null : line.amount().minor(),
            line == null ? null : line.amount().currency().getCurrencyCode()
        };
    }

    @Transactional(readOnly = true)
    public Optional<ReconciliationView> find(String id) {
        return jdbc.sql("select " + COLUMNS + " from reconciliation where id = :id")
                .param("id", id)
                .query((rs, row) -> row(rs).view())
                .optional();
    }

    @Transactional(readOnly = true)
    public List<Row> list(long before, int limit) {
        return jdbc.sql("select " + COLUMNS + " from reconciliation where seq < :before order by seq desc limit :limit")
                .param("before", before)
                .param("limit", limit)
                .query((rs, row) -> row(rs))
                .list();
    }

    @Transactional(readOnly = true)
    public List<ReconciliationView.Mismatch> mismatches(String id) {
        return jdbc.sql("select " + MISMATCH_COLUMNS
                        + " from reconciliation_mismatch m where m.reconciliation_id = :id order by m.position")
                .param("id", id)
                .query((rs, row) -> mismatch(rs))
                .list();
    }

    /**
     * What the current run of each day says about one account, newest day first. That is the run that covers most of the
     * day. A slower run that started earlier may be stored later, so the order of storing alone does not decide.
     */
    @Transactional(readOnly = true)
    public List<ReconciliationView.Mismatch> currentMismatches(AccountId account, int limit) {
        return jdbc.sql("select " + MISMATCH_COLUMNS + """
                         from reconciliation_mismatch m join reconciliation r on r.id = m.reconciliation_id
                        where m.account_id = :account
                          and r.id = (select l.id from reconciliation l where l.day = r.day
                                       order by l.covers_until desc, l.seq desc limit 1)
                        order by r.day desc, m.position limit :limit
                        """)
                .param("account", account.value())
                .param("limit", limit)
                .query((rs, row) -> mismatch(rs))
                .list();
    }

    private static Row row(ResultSet rs) throws SQLException {
        return new Row(
                rs.getLong("seq"),
                new ReconciliationView(
                        rs.getString("id"),
                        rs.getObject("day", LocalDate.class),
                        rs.getObject("covers_until", OffsetDateTime.class).toInstant(),
                        rs.getString("file_sha256"),
                        rs.getInt("file_lines"),
                        rs.getInt("matched"),
                        rs.getInt("mismatches"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()));
    }

    private static ReconciliationView.Mismatch mismatch(ResultSet rs) throws SQLException {
        Reconciliation.Kind kind = Reconciliation.Kind.valueOf(rs.getString("kind"));
        Long ledger = rs.getObject("ledger_amount", Long.class);
        Long file = rs.getObject("file_amount", Long.class);
        return new ReconciliationView.Mismatch(
                kind,
                rs.getString("line_id"),
                rs.getString("transaction_id"),
                rs.getString("account_id"),
                ledger,
                rs.getString("ledger_currency"),
                file,
                rs.getString("file_currency"),
                kind == Reconciliation.Kind.CURRENCY_DIFFERS
                        ? null
                        : Long.valueOf((ledger == null ? 0 : ledger) - (file == null ? 0 : file)));
    }
}
