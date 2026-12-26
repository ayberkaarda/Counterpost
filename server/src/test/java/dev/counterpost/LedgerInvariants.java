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
        assertThat(count(jdbc, "select count(*) from account where type = 'CUSTOMER' and posted - held < 0"))
                .as("overdrawn accounts")
                .isZero();
    }

    private static long count(JdbcClient jdbc, String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
