package dev.counterpost.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.counterpost.domain.Reconciliation.FileLine;
import dev.counterpost.domain.Reconciliation.Kind;
import dev.counterpost.domain.Reconciliation.LedgerMovement;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

class ReconciliationTest {

    private static final AccountId CUSTOMER = new AccountId("CUST-0417");

    @Test
    void findsEachKindOfMismatch() {
        Reconciliation result = Reconciliation.compare(
                List.of(ledger("same", 100), ledger("amount", 250), ledger("currency", 5), ledger("unsettled", -75)),
                List.of(
                        line("L1", "same", 100, "EUR"),
                        line("L2", "amount", 205, "EUR"),
                        line("L3", "currency", 5, "USD"),
                        line("L4", "unknown", 18, "EUR"),
                        line("L5", "same", 100, "EUR")));
        assertThat(result.matched()).isEqualTo(1);
        assertThat(result.mismatches())
                .extracting(Reconciliation.Mismatch::kind)
                .containsExactly(
                        Kind.AMOUNT_DIFFERS,
                        Kind.CURRENCY_DIFFERS,
                        Kind.MISSING_IN_LEDGER,
                        Kind.DUPLICATE_LINE,
                        Kind.MISSING_IN_FILE);
    }

    /** The mismatches explain the whole difference between the two sides, whatever they contain. */
    @Property
    void theMismatchesAddUpToTheDifference(
            @ForAll @Size(max = 20) List<@IntRange(min = -5, max = 5) Integer> ledgerAmounts,
            @ForAll @Size(max = 20) List<@IntRange(max = 25) Integer> fileTransactions) {
        List<LedgerMovement> ledger = new ArrayList<>();
        for (int i = 0; i < ledgerAmounts.size(); i++) {
            ledger.add(ledger("t" + i, ledgerAmounts.get(i)));
        }
        List<FileLine> file = new ArrayList<>();
        for (int i = 0; i < fileTransactions.size(); i++) {
            file.add(line("L" + i, "t" + fileTransactions.get(i), i % 3, "EUR"));
        }
        Reconciliation result = Reconciliation.compare(ledger, file);

        long explained = result.mismatches().stream()
                .mapToLong(m -> (m.ledger() == null ? 0 : m.ledger().amount().minor())
                        - (m.line() == null ? 0 : m.line().amount().minor()))
                .sum();
        long difference = ledger.stream().mapToLong(m -> m.amount().minor()).sum()
                - file.stream().mapToLong(l -> l.amount().minor()).sum();
        assertThat(explained).isEqualTo(difference);
        long lines = result.mismatches().stream().filter(m -> m.line() != null).count();
        assertThat(result.matched() + lines).isEqualTo(file.size());
    }

    private static LedgerMovement ledger(String id, long minor) {
        return new LedgerMovement(id, CUSTOMER, Money.of(minor, "EUR"));
    }

    private static FileLine line(String id, String transaction, long minor, String currency) {
        return new FileLine(id, transaction, Money.of(minor, currency));
    }
}
