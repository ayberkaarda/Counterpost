package dev.counterpost.events;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/** Shows how far Kafka is behind the ledger. The number to alert on: it grows when publishing stops. */
@Component
class OutboxMetrics {

    private static final Logger log = LoggerFactory.getLogger(OutboxMetrics.class);

    private final Outbox outbox;
    private volatile Outbox.Backlog backlog = new Outbox.Backlog(0, 0);

    OutboxMetrics(Outbox outbox, MeterRegistry metrics) {
        this.outbox = outbox;
        metrics.gauge("counterpost.outbox.waiting", this, m -> m.backlog.events());
        metrics.more()
                .timeGauge(
                        "counterpost.outbox.age",
                        java.util.List.of(),
                        this,
                        TimeUnit.SECONDS,
                        m -> m.backlog.ageSeconds());
    }

    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    void measure() {
        try {
            backlog = outbox.backlog();
        } catch (DataAccessException | TransactionException e) {
            log.warn("Could not measure the outbox: {}", e.getMessage());
        }
    }
}
