package dev.counterpost.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The entries of one ledger transaction before they are written. A journal that does not balance cannot be constructed.
 *
 * <p>Credits are positive and debits are negative.
 */
public record Journal(Kind kind, List<Line> lines) {

    public enum Kind {
        DEPOSIT,
        WITHDRAWAL,
        TRANSFER,
        REVERSAL,
        /** Pays the payee of a payment out of its hold. */
        CAPTURE,
        /** Returns captured money to the payer. */
        REFUND;

        /** Captures and refunds belong to a payment and are corrected with a refund instead. */
        boolean isReversible() {
            return this == DEPOSIT || this == WITHDRAWAL || this == TRANSFER;
        }
    }

    /** One entry: {@code amount} is added to the posted balance of {@code account}. */
    public record Line(AccountId account, Money amount) {

        public Line {
            Objects.requireNonNull(account, "account");
            if (amount.minor() == 0) {
                throw new IllegalArgumentException("An entry cannot be zero");
            }
        }
    }

    public Journal {
        Objects.requireNonNull(kind, "kind");
        lines = List.copyOf(lines);
        if (lines.size() < 2) {
            throw new IllegalArgumentException("A journal needs at least two entries");
        }
        Money sum = new Money(0, lines.getFirst().amount().currency());
        Set<AccountId> accounts = new HashSet<>();
        for (Line line : lines) {
            sum = sum.plus(line.amount());
            if (!accounts.add(line.account())) {
                throw new IllegalArgumentException("Account " + line.account() + " appears twice");
            }
        }
        if (sum.minor() != 0) {
            throw new IllegalArgumentException("The entries sum to " + sum.minor() + ", not to zero");
        }
    }

    public AccountId[] accounts() {
        return lines.stream().map(Line::account).toArray(AccountId[]::new);
    }

    /** Money enters from outside: the settlement account is debited, the customer is credited. */
    public static Journal deposit(AccountId settlement, AccountId customer, Money amount) {
        return move(Kind.DEPOSIT, settlement, customer, amount);
    }

    /** Money leaves: the customer is debited, the settlement account is credited. */
    public static Journal withdrawal(AccountId customer, AccountId settlement, Money amount) {
        return move(Kind.WITHDRAWAL, customer, settlement, amount);
    }

    public static Journal transfer(AccountId from, AccountId to, Money amount) {
        if (from.equals(to)) {
            throw new Rejection(
                    Rejection.Code.SAME_ACCOUNT, "The money would not move: both accounts are " + from + ".");
        }
        return move(Kind.TRANSFER, from, to, amount);
    }

    public static Journal capture(AccountId payer, AccountId payee, Money amount) {
        return move(Kind.CAPTURE, payer, payee, amount);
    }

    public static Journal refund(AccountId payee, AccountId payer, Money amount) {
        return move(Kind.REFUND, payee, payer, amount);
    }

    /** The same accounts with the opposite amounts. */
    public Journal reversal() {
        if (!kind.isReversible()) {
            throw new Rejection(Rejection.Code.NOT_REVERSIBLE, "A " + kind + " cannot be reversed.");
        }
        return new Journal(
                Kind.REVERSAL,
                lines.stream()
                        .map(line -> new Line(line.account(), line.amount().negated()))
                        .toList());
    }

    private static Journal move(Kind kind, AccountId from, AccountId to, Money amount) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("The amount must be positive");
        }
        return new Journal(kind, List.of(new Line(from, amount.negated()), new Line(to, amount)));
    }
}
