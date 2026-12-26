package dev.counterpost.events;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.ToDoubleFunction;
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

    /** Null if unknown: after a failure an old number would look like good news. */
    private volatile Outbox.Backlog backlog;

    OutboxMetrics(Outbox outbox, MeterRegistry metrics) {
        this.outbox = outbox;
        metrics.gauge("counterpost.outbox.waiting", this, m -> m.value(Outbox.Backlog::events));
        metrics.more()
                .timeGauge(
                        "counterpost.outbox.age",
                        List.of(),
                        this,
                        TimeUnit.SECONDS,
                        m -> m.value(Outbox.Backlog::ageSeconds));
    }

    private double value(ToDoubleFunction<Outbox.Backlog> number) {
        Outbox.Backlog current = backlog;
        return current == null ? Double.NaN : number.applyAsDouble(current);
    }

    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    void measure() {
        try {
            backlog = outbox.backlog();
        } catch (DataAccessException | TransactionException e) {
            backlog = null;
            log.warn("Could not measure the outbox: {}", e.getMessage());
        }
    }
}
