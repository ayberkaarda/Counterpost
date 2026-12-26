package dev.counterpost;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Recomputes the ledger from its entries and compares it with what is stored. */
public final class LedgerInvariants {

    private LedgerInvariants() {}

    public static void check(JdbcClient jdbc) {
        assertThat(count(jdbc, """
                        select count(*) from (
                          select transaction_id from ledger_entry
                           group by transaction_id having sum(amount) <> 0 or count(*) < 2)
                        """)).as("transactions that do not balance").isZero();
        assertThat(count(jdbc, """
                        select count(*) from ledger_transaction t
                         where not exists (select from ledger_entry e where e.transaction_id = t.id)
                        """)).as("transactions without entries").isZero();
        assertThat(count(jdbc, """
                        select count(*) from account a
                          left join (select account_id, sum(amount) total, count(*) n, max(account_seq) last
                                       from ledger_entry group by account_id) e on e.account_id = a.id
                         where a.posted <> coalesce(e.total, 0)
                            or a.entry_count <> coalesce(e.n, 0) or a.entry_count <> coalesce(e.last, 0)
                        """))
                .as("accounts whose balance differs from their entries")
                .isZero();
        assertThat(count(jdbc, """
                        select count(*) from (
                          select balance_after, posted_at,
                                 sum(amount) over w as running, lag(posted_at) over w as previous
                            from ledger_entry window w as (partition by account_id order by account_seq))
                         where balance_after <> running or previous > posted_at
                        """))
                .as("entries with a wrong running balance or time")
                .isZero();
        assertThat(count(jdbc, """
                        select count(*) from account a
                         where a.held <> (select coalesce(sum(p.amount), 0) from payment p
                                           where p.payer = a.id and p.status = 'AUTHORIZED')
                        """))
                .as("accounts whose hold differs from their open payments")
                .isZero();
        assertThat(count(jdbc, """
                        select count(*) from payment p
                          left join (select t.payment_id,
                                            sum(abs(e.amount)) filter (where t.kind = 'CAPTURE') / 2 as captured,
                                            sum(abs(e.amount)) filter (where t.kind = 'REFUND') / 2 as refunded
                                       from ledger_transaction t join ledger_entry e on e.transaction_id = t.id
                                      where t.payment_id is not null group by t.payment_id) l on l.payment_id = p.id
                         where p.captured <> coalesce(l.captured, 0) or p.refunded <> coalesce(l.refunded, 0)
                        """)).as("payments that differ from the ledger").isZero();
        assertThat(count(jdbc, """
                        select count(*) from ledger_transaction t
                         where (select count(*) from outbox_event o where o.xid = t.xid and o.type <> 'HoldReleased') <> 1
                           and exists (select from idempotency_record r where r.xid = t.xid)
                        """))
                .as("transactions without exactly one event")
                .isZero();
        assertThat(count(jdbc, "select count(*) from account where type = 'CUSTOMER' and posted - held < 0"))
                .as("overdrawn accounts")
                .isZero();
    }

    private static long count(JdbcClient jdbc, String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
