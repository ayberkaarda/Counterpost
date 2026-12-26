package dev.counterpost.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.counterpost.domain.Journal.Kind;
import dev.counterpost.domain.Journal.Line;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.LongRange;
import org.junit.jupiter.api.Test;

class JournalTest {

    private static final AccountId SETTLEMENT = new AccountId("SYS-SETTLE-EUR");
    private static final AccountId ALICE = new AccountId("CUST-0001");

    @Property
    void depositAndWithdrawalAlwaysBalance(@ForAll @LongRange(min = 1) long minor) {
        Money amount = Money.of(minor, "EUR");
        for (Journal journal :
                List.of(Journal.deposit(SETTLEMENT, ALICE, amount), Journal.withdrawal(ALICE, SETTLEMENT, amount))) {
            assertThat(journal.lines().stream()
                            .mapToLong(line -> line.amount().minor())
                            .sum())
                    .isZero();
        }
    }

    @Test
    void depositCreditsTheCustomerAndDebitsSettlement() {
        assertThat(Journal.deposit(SETTLEMENT, ALICE, Money.of(250_00, "EUR")).lines())
                .containsExactly(
                        new Line(SETTLEMENT, Money.of(-250_00, "EUR")), new Line(ALICE, Money.of(250_00, "EUR")));
    }

    @Test
    void refusesEntriesThatDoNotBalance() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Journal(
                        Kind.DEPOSIT,
                        List.of(new Line(SETTLEMENT, Money.of(-100, "EUR")), new Line(ALICE, Money.of(99, "EUR")))))
                .withMessageContaining("sum to -1");
    }

    @Test
    void refusesASingleEntry() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Journal(Kind.DEPOSIT, List.of(new Line(ALICE, Money.of(1, "EUR")))));
    }

    @Test
    void refusesMixedCurrencies() {
        assertThatThrownBy(() -> new Journal(
                        Kind.DEPOSIT,
                        List.of(new Line(SETTLEMENT, Money.of(-100, "EUR")), new Line(ALICE, Money.of(100, "USD")))))
                .isInstanceOfSatisfying(
                        Rejection.class, r -> assertThat(r.code()).isEqualTo(Rejection.Code.CURRENCY_MISMATCH));
    }

    @Test
    void refusesZeroAndNegativeAmounts() {
        for (long minor : new long[] {0, -1, Long.MIN_VALUE}) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Journal.deposit(SETTLEMENT, ALICE, Money.of(minor, "EUR")));
        }
    }

    @Test
    void refusesTheSameAccountTwice() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Journal.deposit(ALICE, ALICE, Money.of(1, "EUR")))
                .withMessageContaining("appears twice");
    }
}
