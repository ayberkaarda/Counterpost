package dev.counterpost.domain;

import java.util.regex.Pattern;

/** The public identifier of an account, chosen by the caller, for example {@code CUST-0417}. */
public record AccountId(String value) implements Comparable<AccountId> {

    public static final String FORMAT = "[A-Z0-9][A-Z0-9-]{2,31}";

    /** Prefix of the accounts that the service opens for itself. */
    public static final String SYSTEM_PREFIX = "SYS-";

    private static final Pattern PATTERN = Pattern.compile(FORMAT);

    public AccountId {
        if (!PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Not an account ID: " + value);
        }
    }

    public boolean isSystem() {
        return value.startsWith(SYSTEM_PREFIX);
    }

    /** Plain code point order. The database column uses the same order, so both sides agree on the lock order. */
    @Override
    public int compareTo(AccountId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
