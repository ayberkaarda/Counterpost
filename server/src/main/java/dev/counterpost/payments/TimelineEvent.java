package dev.counterpost.payments;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One step in the life of a payment.
 *
 * @param released what went from the hold back to available in this step
 * @param paid what the payee has after this step: captured less refunded
 * @param transactionId the ledger transaction of a capture or refund, otherwise null
 * @param payer the payer's balance before and after the step
 * @param request the request that caused the step; null for an expiry, or when the record was deleted after its
 *     retention period
 * @param events what the service announced about it, as long as it is kept in the outbox
 */
public record TimelineEvent(
        Type type,
        long amount,
        long released,
        long paid,
        Instant occurredAt,
        @Nullable String transactionId,
        Balances payer,
        @Nullable Request request,
        List<Announcement> events) {

    public enum Type {
        AUTHORIZED,
        CAPTURED,
        VOIDED,
        EXPIRED,
        REFUNDED
    }

    /** An event and its place in Kafka. The place is null until the event is published. */
    public record Announcement(
            String id,
            String type,
            @Nullable Integer partition,
            @Nullable Long offset,
            @Nullable Instant publishedAt) {}

    public record Balances(long postedBefore, long postedAfter, long availableBefore, long availableAfter) {}

    public record Request(
            String operation, String idempotencyKey, int status, int receivedCount, Instant lastReceivedAt) {}
}
