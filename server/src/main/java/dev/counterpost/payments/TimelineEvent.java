package dev.counterpost.payments;

import java.time.Instant;

/**
 * One step in the life of a payment.
 *
 * @param transactionId the ledger transaction of a capture or refund, otherwise null
 * @param payer the payer's balance before and after the step
 * @param request the request that caused the step; null for an expiry, or when the record was deleted after its
 *     retention period
 */
public record TimelineEvent(
        Type type, long amount, Instant occurredAt, String transactionId, Balances payer, Request request) {

    public enum Type {
        AUTHORIZED,
        CAPTURED,
        VOIDED,
        EXPIRED,
        REFUNDED
    }

    public record Balances(long postedBefore, long postedAfter, long availableBefore, long availableAfter) {}

    public record Request(
            String operation, String idempotencyKey, int status, int receivedCount, Instant lastReceivedAt) {}
}
