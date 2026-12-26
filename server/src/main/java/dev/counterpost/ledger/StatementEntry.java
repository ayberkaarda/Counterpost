package dev.counterpost.ledger;

import dev.counterpost.domain.Journal;
import java.time.Instant;

/** One line of an account statement. {@code seq} counts the entries of the account from 1. */
public record StatementEntry(
        long seq,
        long entryId,
        String transactionId,
        Journal.Kind kind,
        String reference,
        String reverses,
        String paymentId,
        long amount,
        long balanceAfter,
        Instant postedAt) {}
