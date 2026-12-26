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
        WITHDRAWAL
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

    /** Money enters from outside: the settlement account is debited, the customer is credited. */
    public static Journal deposit(AccountId settlement, AccountId customer, Money amount) {
        return move(Kind.DEPOSIT, settlement, customer, amount);
    }

    /** Money leaves: the customer is debited, the settlement account is credited. */
    public static Journal withdrawal(AccountId customer, AccountId settlement, Money amount) {
        return move(Kind.WITHDRAWAL, customer, settlement, amount);
    }

    private static Journal move(Kind kind, AccountId from, AccountId to, Money amount) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("The amount must be positive");
        }
        return new Journal(kind, List.of(new Line(from, amount.negated()), new Line(to, amount)));
    }
}
