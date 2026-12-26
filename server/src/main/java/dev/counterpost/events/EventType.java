package dev.counterpost.events;

/** Everything that the service announces. The wire name is part of the contract in docs/events.md. */
public enum EventType {
    ACCOUNT_OPENED("AccountOpened"),
    MONEY_DEPOSITED("MoneyDeposited"),
    MONEY_WITHDRAWN("MoneyWithdrawn"),
    MONEY_TRANSFERRED("MoneyTransferred"),
    TRANSACTION_REVERSED("TransactionReversed"),
    PAYMENT_AUTHORIZED("PaymentAuthorized"),
    PAYMENT_CAPTURED("PaymentCaptured"),
    PAYMENT_VOIDED("PaymentVoided"),
    PAYMENT_EXPIRED("PaymentExpired"),
    PAYMENT_REFUNDED("PaymentRefunded"),
    HOLD_RELEASED("HoldReleased");

    private final String wireName;

    EventType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
