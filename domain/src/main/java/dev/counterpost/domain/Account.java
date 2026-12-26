package dev.counterpost.domain;

import java.util.Currency;

/** An account as seen by an operation that holds its lock. */
public record Account(AccountId id, Type type, Currency currency, Balance balance) {

    public enum Type {
        /** Belongs to a customer. Its available balance never drops below zero. */
        CUSTOMER,
        /** Mirrors the outside world. It may go negative. */
        SYSTEM
    }

    /** Refuses the operation unless the account can give up {@code amount} right now. */
    public void requireAvailable(Money amount) {
        Money available = balance.available();
        if (type == Type.CUSTOMER && amount.exceeds(available)) {
            throw new Rejection(
                    Rejection.Code.INSUFFICIENT_FUNDS,
                    "Account %s has %d available, %d is needed.".formatted(id, available.minor(), amount.minor()));
        }
    }

    /** Refuses system accounts: only the service itself moves money on those. */
    public void requireCustomer() {
        if (type == Type.SYSTEM) {
            throw new Rejection(Rejection.Code.SYSTEM_ACCOUNT, "Account " + id + " belongs to the system.");
        }
    }

    public void requireCurrency(Currency expected) {
        if (!currency.equals(expected)) {
            throw new Rejection(
                    Rejection.Code.CURRENCY_MISMATCH,
                    "Account %s is in %s, the request is in %s.".formatted(id, currency, expected));
        }
    }
}
