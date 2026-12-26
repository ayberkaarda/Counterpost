package dev.counterpost.ledger;

import dev.counterpost.domain.Journal;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** One line of an account statement. {@code seq} counts the entries of the account from 1. */
public record StatementEntry(
        long seq,
        long entryId,
        String transactionId,
        Journal.Kind kind,
        @Nullable String reference,
        @Nullable String reverses,
        @Nullable String paymentId,
        long amount,
        long balanceAfter,
        Instant postedAt) {}
