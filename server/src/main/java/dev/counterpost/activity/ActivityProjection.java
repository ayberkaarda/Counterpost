package dev.counterpost.activity;

import dev.counterpost.domain.AccountId;
import dev.counterpost.events.ProcessedEvents;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** What went in and out of each customer account per UTC day. Built from events alone, never from the ledger tables. */
@Repository
class ActivityProjection {

    static final String CONSUMER = "activity";

    /** The part of an event that this consumer reads. It ignores fields that it does not know. */
    record Transaction(String currency, Instant postedAt, List<Entry> entries) {}

    record Entry(String accountId, long amount) {}

    private final JdbcClient jdbc;
    private final ProcessedEvents processed;

    ActivityProjection(JdbcClient jdbc, ProcessedEvents processed) {
        this.jdbc = jdbc;
        this.processed = processed;
    }

    @Transactional
    public void apply(String eventId, Transaction transaction) {
        if (!processed.firstTime(CONSUMER, eventId)) {
            return;
        }
        LocalDate day = transaction.postedAt().atOffset(ZoneOffset.UTC).toLocalDate();
        transaction.entries().stream()
                .filter(entry -> !new AccountId(entry.accountId()).isSystem())
                // One order for all consumer threads, so that they cannot deadlock.
                .sorted(Comparator.comparing(Entry::accountId))
                .forEach(entry -> add(entry, day, transaction.currency()));
    }

    private void add(Entry entry, LocalDate day, String currency) {
        jdbc.sql("""
                        insert into daily_activity as d (account_id, day, currency, credits, debits, entries)
                        values (:account, :day, :currency, greatest(:amount, 0), greatest(-:amount, 0), 1)
                        on conflict (account_id, day) do update
                           set credits = d.credits + excluded.credits,
                               debits = d.debits + excluded.debits,
                               entries = d.entries + 1
                        """)
                .param("account", entry.accountId())
                .param("day", day)
                .param("currency", currency)
                .param("amount", entry.amount(), Types.BIGINT)
                .update();
    }

    @Transactional(readOnly = true)
    public List<DailyActivity> between(AccountId account, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        select day, currency, credits, debits, entries from daily_activity
                         where account_id = :account and day between :from and :to order by day
                        """)
                .param("account", account.value())
                .param("from", from)
                .param("to", to)
                .query(DailyActivity.class)
                .list();
    }
}
