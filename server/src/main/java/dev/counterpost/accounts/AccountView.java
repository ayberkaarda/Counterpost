package dev.counterpost.accounts;

import dev.counterpost.domain.Account;
import java.time.Instant;

/** An account with its current balance. Amounts are in minor units. */
public record AccountView(
        String id,
        Account.Type type,
        String currency,
        String name,
        long posted,
        long held,
        long available,
        Instant openedAt) {}
