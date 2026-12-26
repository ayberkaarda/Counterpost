package dev.counterpost.domain;

/** Posted is the sum of all entries. Held is reserved by open authorizations. Available is what can be spent. */
public record Balance(Money posted, Money held) {

    public Balance {
        if (held.minor() < 0) {
            throw new IllegalArgumentException("Held cannot be negative");
        }
    }

    public Money available() {
        return posted.minus(held);
    }
}
