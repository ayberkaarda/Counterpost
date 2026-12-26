package dev.counterpost.idempotency;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** @param retention how long a key is remembered at least; the database does not allow less than a day */
@ConfigurationProperties("counterpost.idempotency")
record IdempotencyProperties(@DefaultValue("30d") Duration retention) {

    IdempotencyProperties {
        if (retention.compareTo(Duration.ofDays(1)) < 0) {
            throw new IllegalArgumentException("Idempotency keys must be kept for at least a day");
        }
    }
}
