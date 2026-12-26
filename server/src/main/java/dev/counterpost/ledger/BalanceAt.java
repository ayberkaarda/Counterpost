package dev.counterpost.ledger;

import java.time.Instant;

/** The balance of an account at a point in time, in minor units. */
public record BalanceAt(String accountId, String currency, Instant asOf, long posted, long held, long available) {}
