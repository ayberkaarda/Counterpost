package dev.counterpost.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.counterpost.domain.Payment.Status;
import dev.counterpost.domain.Rejection.Code;
import java.time.Instant;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PaymentTest {

    private static final Instant EXPIRY = Instant.parse("2026-01-08T00:00:00Z");

    @Test
    void capturesUpToTheHold() {
        Payment payment = payment(Status.AUTHORIZED, 0, 0);
        assertThatCode(() -> payment.requireCapturable(eur(180_00), EXPIRY.minusNanos(1)))
                .doesNotThrowAnyException();
        refused(Code.AMOUNT_EXCEEDS_HOLD, () -> payment.requireCapturable(eur(180_01), EXPIRY.minusNanos(1)));
        refused(Code.AMOUNT_EXCEEDS_HOLD, () -> payment.requireCapturable(eur(0), EXPIRY.minusNanos(1)));
    }

    @Test
    void theHoldIsOverAtTheMomentItExpires() {
        Payment payment = payment(Status.AUTHORIZED, 0, 0);
        refused(Code.PAYMENT_NOT_AUTHORIZED, () -> payment.requireCapturable(eur(1), EXPIRY));
        refused(Code.PAYMENT_NOT_AUTHORIZED, () -> payment.requireOpen(EXPIRY));
    }

    @ParameterizedTest
    @EnumSource(value = Status.class, names = "AUTHORIZED", mode = EnumSource.Mode.EXCLUDE)
    void aHoldEndsOnlyOnce(Status status) {
        refused(Code.PAYMENT_NOT_AUTHORIZED, () -> payment(status, 0, 0).requireOpen(Instant.EPOCH));
    }

    @Test
    void refundsUpToWhatIsLeftOfTheCapture() {
        Payment payment = payment(Status.CAPTURED, 142_50, 30_00);
        assertThat(payment.refundable()).isEqualTo(eur(112_50));
        assertThatCode(() -> payment.requireRefundable(eur(112_50))).doesNotThrowAnyException();
        refused(Code.AMOUNT_EXCEEDS_CAPTURE, () -> payment.requireRefundable(eur(112_51)));
        refused(Code.PAYMENT_NOT_CAPTURED, () -> payment(Status.VOIDED, 0, 0).requireRefundable(eur(1)));
    }

    private static void refused(Code code, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        Rejection.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private static Payment payment(Status status, long captured, long refunded) {
        return new Payment(
                "pay_1",
                new AccountId("CUST-0417"),
                new AccountId("CUST-2203"),
                eur(180_00),
                status,
                eur(captured),
                eur(refunded),
                EXPIRY);
    }

    private static Money eur(long minor) {
        return Money.of(minor, "EUR");
    }
}
