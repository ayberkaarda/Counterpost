package dev.counterpost.payments;

import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Balance;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Payment;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class PaymentStore {

    /** A payment and its position in the list of all payments. */
    record Row(long seq, PaymentView payment) {}

    private static final String COLUMNS = """
            seq, id, payer, payee, currency, amount, status, captured, refunded, reference, authorized_at, expires_at,
            closed_at
            """;

    private final JdbcClient jdbc;

    PaymentStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Adds an authorization. The database adds the amount to what the payer's account holds. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void authorize(
            String id,
            AccountId payer,
            AccountId payee,
            Money amount,
            String reference,
            Instant at,
            Instant expiresAt) {
        jdbc.sql("""
                        insert into payment
                               (id, payer, payee, currency, amount, reference, authorized_at, expires_at)
                        values (:id, :payer, :payee, :currency, :amount, :reference, :at, :expiresAt)
                        """)
                .param("id", id)
                .param("payer", payer.value())
                .param("payee", payee.value())
                .param("currency", amount.currency().getCurrencyCode())
                .param("amount", amount.minor())
                .param("reference", reference)
                .param("at", utc(at))
                .param("expiresAt", utc(expiresAt))
                .update();
    }

    /** Ends the hold. The database takes the authorized amount off what the payer's account holds. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void close(String id, Payment.Status status, long captured, Instant at) {
        jdbc.sql("update payment set status = :status, captured = :captured, closed_at = :at where id = :id")
                .param("status", status.name())
                .param("captured", captured)
                .param("at", utc(at))
                .param("id", id)
                .update();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void addRefund(String id, Money amount) {
        jdbc.sql("update payment set refunded = refunded + :amount where id = :id")
                .param("amount", amount.minor())
                .param("id", id)
                .update();
    }

    /** Locks the payment until the end of the transaction. Always before any account. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Payment> lock(String id) {
        return jdbc.sql("select " + COLUMNS + " from payment where id = :id for update")
                .param("id", id)
                .query((rs, row) -> payment(rs))
                .optional();
    }

    /** Open payments that are past their expiry, oldest first. */
    @Transactional(readOnly = true)
    public List<String> expired(int limit) {
        return jdbc.sql("""
                        select id from payment where status = 'AUTHORIZED' and expires_at <= clock_timestamp()
                         order by expires_at limit :limit
                        """).param("limit", limit).query(String.class).list();
    }

    /** Locks the payment if it is still open and nobody else is working on it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Payment> lockIfOpen(String id) {
        return jdbc.sql("select " + COLUMNS
                        + " from payment where id = :id and status = 'AUTHORIZED' for update skip locked")
                .param("id", id)
                .query((rs, row) -> payment(rs))
                .optional();
    }

    @Transactional(readOnly = true)
    public Optional<PaymentView> find(String id) {
        return jdbc.sql("select " + COLUMNS + " from payment where id = :id")
                .param("id", id)
                .query((rs, row) -> view(rs))
                .optional();
    }

    /** Payments, newest first, with a sequence number below {@code before}. Null filters match everything. */
    @Transactional(readOnly = true)
    public List<Row> list(String account, String payer, Payment.Status status, long before, int limit) {
        return jdbc.sql("select " + COLUMNS + """
                         from payment
                        where seq < :before
                          and (cast(:account as text) is null or payer = :account or payee = :account)
                          and (cast(:payer as text) is null or payer = :payer)
                          and (cast(:status as text) is null or status = :status)
                        order by seq desc limit :limit
                        """)
                .param("before", before)
                .param("account", account)
                .param("payer", payer)
                .param("status", status == null ? null : status.name())
                .param("limit", limit)
                .query((rs, row) -> new Row(rs.getLong("seq"), view(rs)))
                .list();
    }

    /** What the payments of an account held at a time. The caller must have closed the account until then. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long heldAt(AccountId payer, Instant at) {
        return jdbc.sql("""
                        select coalesce(sum(amount), 0) from payment
                         where payer = :payer and authorized_at <= :at and (closed_at is null or closed_at > :at)
                        """)
                .param("payer", payer.value())
                .param("at", utc(at))
                .query(Long.class)
                .single();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void addEvent(
            String paymentId,
            TimelineEvent.Type type,
            Money amount,
            String transactionId,
            Instant at,
            Balance before,
            Balance after) {
        jdbc.sql("""
                        insert into payment_event (payment_id, type, amount, transaction_id, occurred_at,
                                                   posted_before, held_before, posted_after, held_after)
                        values (:payment, :type, :amount, :transaction, :at,
                                :postedBefore, :heldBefore, :postedAfter, :heldAfter)
                        """)
                .param("payment", paymentId)
                .param("type", type.name())
                .param("amount", amount.minor())
                .param("transaction", transactionId)
                .param("at", utc(at))
                .param("postedBefore", before.posted().minor())
                .param("heldBefore", before.held().minor())
                .param("postedAfter", after.posted().minor())
                .param("heldAfter", after.held().minor())
                .update();
    }

    @Transactional(readOnly = true)
    public List<TimelineEvent> timeline(String paymentId) {
        return jdbc.sql("""
                        select e.type, e.amount, e.occurred_at, e.transaction_id,
                               case when e.type in ('CAPTURED', 'VOIDED', 'EXPIRED') then e.held_before - e.held_after
                                    else 0 end - case when e.type = 'CAPTURED' then e.amount else 0 end as released,
                               sum(case e.type when 'CAPTURED' then e.amount when 'REFUNDED' then -e.amount else 0 end)
                                   over (order by e.id)::bigint as paid,
                               e.posted_before, e.held_before, e.posted_after, e.held_after,
                               r.operation, r.key, r.status, r.received_count, r.last_received_at, e.xid::text as xid
                          from payment_event e left join idempotency_record r on r.xid = e.xid
                         where e.payment_id = :payment order by e.id
                        """)
                .param("payment", paymentId)
                .query((rs, row) -> new TimelineEvent(
                        TimelineEvent.Type.valueOf(rs.getString("type")),
                        rs.getLong("amount"),
                        rs.getLong("released"),
                        rs.getLong("paid"),
                        instant(rs, "occurred_at"),
                        rs.getString("transaction_id"),
                        new TimelineEvent.Balances(
                                rs.getLong("posted_before"),
                                rs.getLong("posted_after"),
                                rs.getLong("posted_before") - rs.getLong("held_before"),
                                rs.getLong("posted_after") - rs.getLong("held_after")),
                        rs.getString("key") == null
                                ? null
                                : new TimelineEvent.Request(
                                        rs.getString("operation"),
                                        rs.getString("key"),
                                        rs.getInt("status"),
                                        rs.getInt("received_count"),
                                        instant(rs, "last_received_at")),
                        announcements(rs.getString("xid"), paymentId)))
                .list();
    }

    private List<TimelineEvent.Announcement> announcements(String xid, String paymentId) {
        return jdbc.sql("""
                        select id, type, kafka_partition, kafka_offset, published_at from outbox_event
                         where xid = cast(:xid as xid8) and key = :payment order by seq
                        """)
                .param("xid", xid)
                .param("payment", paymentId)
                .query((rs, row) -> new TimelineEvent.Announcement(
                        rs.getString("id"),
                        rs.getString("type"),
                        rs.getObject("kafka_partition", Integer.class),
                        rs.getObject("kafka_offset", Long.class),
                        instant(rs, "published_at")))
                .list();
    }

    private static Payment payment(ResultSet rs) throws SQLException {
        Currency currency = Currency.getInstance(rs.getString("currency"));
        return new Payment(
                rs.getString("id"),
                new AccountId(rs.getString("payer")),
                new AccountId(rs.getString("payee")),
                new Money(rs.getLong("amount"), currency),
                Payment.Status.valueOf(rs.getString("status")),
                new Money(rs.getLong("captured"), currency),
                new Money(rs.getLong("refunded"), currency),
                instant(rs, "expires_at"));
    }

    private static PaymentView view(ResultSet rs) throws SQLException {
        return new PaymentView(
                rs.getString("id"),
                rs.getString("payer"),
                rs.getString("payee"),
                rs.getString("currency"),
                rs.getLong("amount"),
                Payment.Status.valueOf(rs.getString("status")),
                rs.getLong("captured"),
                rs.getLong("refunded"),
                rs.getLong("captured") - rs.getLong("refunded"),
                rs.getString("reference"),
                instant(rs, "authorized_at"),
                instant(rs, "expires_at"),
                instant(rs, "closed_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
