package dev.counterpost.idempotency;

import java.time.Duration;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class IdempotencyStore {

    record Saved(String operation, String requestHash, int status, String location, String body) {}

    private final JdbcClient jdbc;

    IdempotencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Claims the key for this transaction. If another transaction is working on the same key, this waits for it to end.
     *
     * @return false if the key was used before
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean claim(IdempotencyKey key, String requestHash) {
        return jdbc.sql("""
                        insert into idempotency_record (client, key, operation, request_hash)
                        values (:client, :key, :operation, :hash)
                        on conflict (client, key) do nothing
                        """)
                        .param("client", key.client())
                        .param("key", key.key())
                        .param("operation", key.operation())
                        .param("hash", requestHash)
                        .update()
                == 1;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(IdempotencyKey key, int status, String location, String body) {
        jdbc.sql("""
                        update idempotency_record set status = :status, location = :location, body = :body
                         where client = :client and key = :key
                        """)
                .param("status", status)
                .param("location", location)
                .param("body", body)
                .param("client", key.client())
                .param("key", key.key())
                .update();
    }

    /** Counts one more arrival of the request and returns what was stored. Empty if the record has just expired. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Saved> receiveAgain(IdempotencyKey key) {
        return jdbc.sql("""
                        update idempotency_record
                           set received_count = received_count + 1, last_received_at = clock_timestamp()
                         where client = :client and key = :key
                        returning operation, request_hash, status, location, body
                        """)
                .param("client", key.client())
                .param("key", key.key())
                .query((rs, row) -> new Saved(
                        rs.getString("operation"),
                        rs.getString("request_hash"),
                        rs.getInt("status"),
                        rs.getString("location"),
                        rs.getString("body")))
                .optional();
    }

    @Transactional
    public int deleteOlderThan(Duration retention) {
        return jdbc.sql("""
                        delete from idempotency_record
                         where created_at < clock_timestamp() - make_interval(secs => :seconds)
                        """).param("seconds", retention.toSeconds()).update();
    }
}
