package dev.counterpost.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void overflowFailsInsteadOfWrappingAround() {
        Money max = Money.of(Long.MAX_VALUE, "EUR");
        Money one = Money.of(1, "EUR");
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(() -> max.plus(one));
        assertThatExceptionOfType(ArithmeticException.class)
                .isThrownBy(() -> Money.of(Long.MIN_VALUE, "EUR").negated());
    }

    @Test
    void refusesUnknownCurrenciesAndThoseWithoutMinorUnits() {
        assertThatIllegalArgumentException().isThrownBy(() -> Money.of(1, "ZZZ"));
        assertThatIllegalArgumentException().isThrownBy(() -> Money.of(1, "XAU"));
    }

    @Test
    void availableIsPostedMinusHeld() {
        Balance balance = new Balance(Money.of(159_690, "EUR"), Money.of(34_140, "EUR"));
        assertThat(balance.available()).isEqualTo(Money.of(125_550, "EUR"));
    }
}
