package dev.counterpost.events;

import dev.counterpost.web.Ids;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Stores events in the transaction of the change they describe (docs/adr/0007). */
@Repository
public class Outbox {

    record Waiting(long seq, String id, String type, String key, String payload) {}

    record Published(long seq, int partition, long offset) {}

    private static final String ID_PREFIX = "evt";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Adds an event.
     *
     * @param key events with the same key are published in the order in which they were added, provided that the caller
     *     holds a lock that every writer of this key takes
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(EventType type, String key, Instant occurredAt, Object data) {
        String id = Ids.next(ID_PREFIX);
        jdbc.sql("insert into outbox_event (id, type, key, payload) values (:id, :type, :key, :payload)")
                .param("id", id)
                .param("type", type.wireName())
                .param("key", key)
                .param("payload", json.writeValueAsString(new Envelope<>(id, type.wireName(), occurredAt, data)))
                .update();
    }

    /** Makes this transaction the only publisher until it ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean becomePublisher() {
        return jdbc.sql("select pg_try_advisory_xact_lock(hashtext('counterpost.outbox'))")
                .query(Boolean.class)
                .single();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<Waiting> waiting(int limit) {
        return jdbc.sql("""
                        select seq, id, type, key, payload from outbox_event
                         where published_at is null order by seq limit :limit
                        """).param("limit", limit).query(Waiting.class).list();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void markPublished(List<Published> events) {
        jdbc.sql("""
                        update outbox_event o
                           set published_at = clock_timestamp(), kafka_partition = p.partition, kafka_offset = p.position
                          from unnest(:seqs::bigint[], :partitions::integer[], :offsets::bigint[])
                               as p (seq, partition, position)
                         where o.seq = p.seq
                        """)
                .param("seqs", events.stream().map(Published::seq).toArray(Long[]::new), Types.ARRAY)
                .param("partitions", events.stream().map(Published::partition).toArray(Integer[]::new), Types.ARRAY)
                .param("offsets", events.stream().map(Published::offset).toArray(Long[]::new), Types.ARRAY)
                .update();
    }

    @Transactional
    public int deletePublishedBefore(Duration retention) {
        return jdbc.sql(
                        "delete from outbox_event where published_at < clock_timestamp() - make_interval(secs => :seconds)")
                .param("seconds", retention.toSeconds())
                .update();
    }
}
