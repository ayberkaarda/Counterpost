package dev.counterpost.web;

import java.security.SecureRandom;

/** Random public identifiers: a prefix and 16 characters of Crockford base 32, which is 80 random bits. */
public final class Ids {

    public static final String TRANSACTION = "txn_[0-9A-Z]{16}";

    public static final String PAYMENT = "pay_[0-9A-Z]{16}";

    public static final String RECONCILIATION = "rec_[0-9A-Z]{16}";

    public static final String EVENT = "evt_[0-9A-Z]{16}";

    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {}

    public static String next(String prefix) {
        byte[] random = new byte[16];
        RANDOM.nextBytes(random);
        StringBuilder id =
                new StringBuilder(prefix.length() + 17).append(prefix).append('_');
        for (byte b : random) {
            id.append(ALPHABET[b & 31]);
        }
        return id.toString();
    }
}
