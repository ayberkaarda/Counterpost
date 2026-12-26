package dev.counterpost.payments;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Releases expired holds, one database transaction each. Several instances can run it at the same time. A hold on a busy
 * account is left for the next run and does not keep the others waiting.
 */
@Component
class HoldExpiry {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiry.class);

    private static final int BATCH = 500;

    private final PaymentStore store;
    private final PaymentService payments;
    private final Counter expired;

    HoldExpiry(PaymentStore store, PaymentService payments, MeterRegistry metrics) {
        this.expired = Counter.builder("counterpost.payments.expired")
                .description("Holds that were released because they expired")
                .register(metrics);
        this.store = store;
        this.payments = payments;
    }

    @Scheduled(fixedDelayString = "${counterpost.payments.expiry-interval}")
    void run() {
        int released = 0;
        for (String id : store.expired(BATCH)) {
            try {
                if (payments.expire(id)) {
                    released++;
                    expired.increment();
                }
            } catch (DataAccessException e) {
                log.warn("Could not release the hold of {} yet: {}", id, e.getMessage());
            }
        }
        if (released > 0) {
            log.info("Released {} expired holds", released);
        }
    }
}
