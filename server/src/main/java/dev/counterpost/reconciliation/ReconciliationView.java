package dev.counterpost.reconciliation;

import dev.counterpost.domain.Reconciliation;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The result of comparing one file with the ledger.
 *
 * @param coversUntil ledger transactions up to this time were compared; before the end of the day if it was not over
 */
public record ReconciliationView(
        String id,
        LocalDate date,
        Instant coversUntil,
        String fileSha256,
        int fileLines,
        int matched,
        int mismatchCount,
        Instant createdAt) {

    /**
     * Amounts are in minor units, positive for money that came in.
     *
     * @param accountId the customer, or null if the ledger does not know the transaction
     * @param difference ledger less file; null if the currencies differ
     */
    public record Mismatch(
            Reconciliation.Kind kind,
            @Nullable String lineId,
            String transactionId,
            @Nullable String accountId,
            @Nullable Long ledgerAmount,
            @Nullable String ledgerCurrency,
            @Nullable Long fileAmount,
            @Nullable String fileCurrency,
            @Nullable Long difference) {}

    /** A run with everything that it found. */
    public record Report(ReconciliationView reconciliation, List<Mismatch> mismatches) {}
}
