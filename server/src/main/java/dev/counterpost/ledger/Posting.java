package dev.counterpost.ledger;

import dev.counterpost.domain.Journal;
import java.time.Instant;

/**
 * A journal with what the ledger records about it.
 *
 * @param reverses the transaction that this one corrects, or null
 * @param paymentId the payment that this transaction captures or refunds, or null
 * @param at the time from {@code Accounts.nextTime}, or null to take it when the journal is written
 */
public record Posting(Journal journal, String reference, String reverses, String paymentId, Instant at) {

    static Posting of(Journal journal, String reference) {
        return new Posting(journal, reference, null, null, null);
    }

    static Posting reversal(Journal journal, String reference, String reverses) {
        return new Posting(journal, reference, reverses, null, null);
    }

    public static Posting forPayment(Journal journal, String reference, String paymentId, Instant at) {
        return new Posting(journal, reference, null, paymentId, at);
    }
}
