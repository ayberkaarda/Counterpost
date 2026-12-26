package dev.counterpost.ledger;

import dev.counterpost.domain.Journal;
import java.time.Instant;
import java.util.List;

/** A committed ledger transaction. Amounts are signed minor units and sum to zero. */
public record PostedTransaction(
        String id, Journal.Kind kind, String currency, String reference, Instant postedAt, List<Entry> entries) {

    public record Entry(long id, String accountId, long amount, long balanceAfter) {}
}
