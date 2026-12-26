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

    @Transactional
    public int deleteOlderThan(Duration retention) {
        return jdbc.sql(
                        "delete from processed_event where processed_at < clock_timestamp() - make_interval(secs => :seconds)")
                .param("seconds", retention.toSeconds())
                .update();
    }
}
