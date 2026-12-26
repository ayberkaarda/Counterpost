package dev.counterpost.payments;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Releases expired holds, one database transaction each. Several instances can run it at the same time. */
@Component
class HoldExpiry {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiry.class);

    private final PaymentService payments;

    HoldExpiry(PaymentService payments) {
        this.payments = payments;
    }

    @Scheduled(fixedDelayString = "${counterpost.payments.expiry-interval}")
    void run() {
        int released = 0;
        while (payments.expireNext()) {
            released++;
        }
        if (released > 0) {
            log.info("Released {} expired holds", released);
        }
    }
}
