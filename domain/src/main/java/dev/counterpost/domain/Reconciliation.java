package dev.counterpost.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares what the ledger moved through the settlement accounts with what the settlement file says.
 *
 * <p>Amounts are seen from outside on both sides: money that came in is positive, money that went out is negative.
 */
public record Reconciliation(int matched, List<Mismatch> mismatches) {

    public record LedgerMovement(String transactionId, AccountId customer, Money amount) {}

    public record FileLine(String lineId, String transactionId, Money amount) {}

    public enum Kind {
        AMOUNT_DIFFERS,
        CURRENCY_DIFFERS,
        MISSING_IN_FILE,
        MISSING_IN_LEDGER,
        /** The file names a transaction again that an earlier line has already settled. */
        DUPLICATE_LINE
    }

    /**
     * A disagreement between the two sides.
     *
     * @param customer whose money it is about, or null if the ledger does not know the transaction
     * @param ledger null for {@code MISSING_IN_LEDGER} and {@code DUPLICATE_LINE}
     * @param line null for {@code MISSING_IN_FILE}
     */
    public record Mismatch(Kind kind, AccountId customer, LedgerMovement ledger, FileLine line) {}

    public Reconciliation {
        mismatches = List.copyOf(mismatches);
    }

    public static Reconciliation compare(List<LedgerMovement> ledger, List<FileLine> file) {
        Map<String, LedgerMovement> open = new LinkedHashMap<>();
        for (LedgerMovement movement : ledger) {
            open.put(movement.transactionId(), movement);
        }
        Map<String, AccountId> settled = new HashMap<>();
        List<Mismatch> mismatches = new ArrayList<>();
        int matched = 0;
        for (FileLine line : file) {
            LedgerMovement movement = open.remove(line.transactionId());
            if (movement != null) {
                settled.put(line.transactionId(), movement.customer());
                if (movement.amount().equals(line.amount())) {
                    matched++;
                } else {
                    boolean sameCurrency =
                            movement.amount().currency().equals(line.amount().currency());
                    mismatches.add(new Mismatch(
                            sameCurrency ? Kind.AMOUNT_DIFFERS : Kind.CURRENCY_DIFFERS,
                            movement.customer(),
                            movement,
                            line));
                }
            } else {
                AccountId customer = settled.get(line.transactionId());
                mismatches.add(new Mismatch(
                        customer == null ? Kind.MISSING_IN_LEDGER : Kind.DUPLICATE_LINE, customer, null, line));
            }
        }
        for (LedgerMovement movement : open.values()) {
            mismatches.add(new Mismatch(Kind.MISSING_IN_FILE, movement.customer(), movement, null));
        }
        return new Reconciliation(matched, mismatches);
    }
}
