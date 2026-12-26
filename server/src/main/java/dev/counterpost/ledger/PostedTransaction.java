package dev.counterpost.ledger;

import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Journal;
import dev.counterpost.domain.Money;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A ledger transaction. Amounts are signed minor units and sum to zero.
 *
 * @param reverses the transaction that this one corrects, or null
 * @param reversedBy the transaction that corrected this one, or null
 * @param paymentId the payment that this transaction captured or refunded, or null
 */
public record PostedTransaction(
        String id,
        Journal.Kind kind,
        String currency,
        @Nullable String reference,
        @Nullable String reverses,
        @Nullable String reversedBy,
        @Nullable String paymentId,
        Instant postedAt,
        List<Entry> entries) {

    public record Entry(long id, String accountId, long amount, long balanceAfter) {}

    PostedTransaction withEntries(List<Entry> entries) {
        return new PostedTransaction(id, kind, currency, reference, reverses, reversedBy, paymentId, postedAt, entries);
    }

    /** The journal that produced this transaction. */
    Journal toJournal() {
        return new Journal(
                kind,
                entries.stream()
                        .map(entry ->
                                new Journal.Line(new AccountId(entry.accountId()), Money.of(entry.amount(), currency)))
                        .toList());
    }
}
