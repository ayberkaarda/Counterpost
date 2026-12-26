package dev.counterpost.domain;

import java.time.Instant;

/**
 * A two-step payment. The authorization holds money of the payer. Exactly one of capture, void and expiry ends the hold.
 * Captured money can be refunded in parts.
 *
 * @param amount what was authorized
 * @param captured what the payee received; the rest of the hold was released
 * @param refunded what went back to the payer after the capture
 */
public record Payment(
        String id,
        AccountId payer,
        AccountId payee,
        Money amount,
        Status status,
        Money captured,
        Money refunded,
        Instant expiresAt) {

    public enum Status {
        AUTHORIZED,
        CAPTURED,
        VOIDED,
        EXPIRED
    }

    /** What can still be refunded. */
    public Money refundable() {
        return captured.minus(refunded);
    }

    public void requireCapturable(Money part, Instant now) {
        requireOpen(now);
        if (!part.isPositive() || part.exceeds(amount)) {
            throw new Rejection(
                    Rejection.Code.AMOUNT_EXCEEDS_HOLD,
                    "Payment %s holds %d, %d cannot be captured.".formatted(id, amount.minor(), part.minor()));
        }
    }

    /** A hold that is past its expiry is over, even if the job that releases it has not come to it yet. */
    public void requireOpen(Instant now) {
        if (status != Status.AUTHORIZED || !now.isBefore(expiresAt)) {
            throw new Rejection(
                    Rejection.Code.PAYMENT_NOT_AUTHORIZED,
                    "Payment %s is %s.".formatted(id, status == Status.AUTHORIZED ? Status.EXPIRED : status));
        }
    }

    public void requireRefundable(Money part) {
        if (status != Status.CAPTURED) {
            throw new Rejection(
                    Rejection.Code.PAYMENT_NOT_CAPTURED,
                    "Payment %s is %s, there is nothing to refund.".formatted(id, status));
        }
        if (!part.isPositive() || part.exceeds(refundable())) {
            throw new Rejection(
                    Rejection.Code.AMOUNT_EXCEEDS_CAPTURE,
                    "Payment %s has %d left to refund, %d is too much."
                            .formatted(id, refundable().minor(), part.minor()));
        }
    }
}
