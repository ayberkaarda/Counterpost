package dev.counterpost.payments;

import dev.counterpost.domain.Payment;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A payment as clients see it. Amounts are in minor units.
 *
 * @param amount what was authorized
 * @param refundable what can still be refunded
 * @param closedAt when the hold ended, or null while it is open
 */
public record PaymentView(
        String id,
        String payerAccountId,
        String payeeAccountId,
        String currency,
        long amount,
        Payment.Status status,
        long captured,
        long refunded,
        long refundable,
        @Nullable String reference,
        Instant authorizedAt,
        Instant expiresAt,
        @Nullable Instant closedAt) {}
