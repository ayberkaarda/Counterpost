package dev.counterpost.domain;

import java.util.Objects;

/** A business rule refused the operation. Nothing was changed, and repeating the same request gives the same answer. */
public final class Rejection extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Code {
        INSUFFICIENT_FUNDS,
        BALANCE_LIMIT_EXCEEDED,
        CURRENCY_MISMATCH,
        SAME_ACCOUNT,
        SYSTEM_ACCOUNT,
        NOT_REVERSIBLE,
        ALREADY_REVERSED,
        PAYMENT_NOT_AUTHORIZED,
        PAYMENT_NOT_CAPTURED,
        AMOUNT_EXCEEDS_HOLD,
        AMOUNT_EXCEEDS_CAPTURE,
        IDEMPOTENCY_KEY_REUSED
    }

    private final Code code;

    public Rejection(Code code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code);
    }

    public Code code() {
        return code;
    }
}
