package dev.counterpost.events;

import java.time.Duration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Lets a consumer apply each event once, although Kafka may deliver it several times. */
@Repository
public class ProcessedEvents {

    private final JdbcClient jdbc;

    ProcessedEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Remembers the event together with its effect, in the transaction of the caller.
     *
     * @return false if this consumer has already applied it
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstTime(String consumer, String eventId) {
        return jdbc.sql("""
                        insert into processed_event (consumer, event_id) values (:consumer, :event)
                        on conflict do nothing
                        """).param("consumer", consumer).param("event", eventId).update() == 1;
    }

    /** Keeps the memory of events that are still in the outbox: those will be sent again. */
    @Transactional
    public int deleteOlderThan(Duration retention) {
        return jdbc.sql("""
                        delete from processed_event p
                         where p.processed_at < clock_timestamp() - make_interval(secs => :seconds)
                           and not exists (select from outbox_event o
                                            where o.id = p.event_id and o.published_at is null)
                        """).param("seconds", retention.toSeconds()).update();
    }
}
