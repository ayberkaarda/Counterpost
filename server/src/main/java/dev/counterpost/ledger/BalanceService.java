package dev.counterpost.ledger;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.AccountId;
import dev.counterpost.web.ApiException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Balances at a point in time. */
@Service
public class BalanceService {

    private final Accounts accounts;
    private final Ledger ledger;

    BalanceService(Accounts accounts, Ledger ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    /** The balance at {@code asOf}, or now if it is null. The same question about the past always has the same answer. */
    @Transactional
    public BalanceAt balance(AccountId id, Instant asOf) {
        Accounts.SharedLock lock = accounts.lockShared(id);
        Instant at = asOf == null ? lock.lockedAt() : asOf.truncatedTo(ChronoUnit.MICROS);
        if (at.isAfter(lock.lockedAt())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "as_of_in_future", "asOf is in the future.");
        }
        long posted = ledger.postedAt(id, at);
        long held = 0;
        return new BalanceAt(id.value(), lock.currency(), at, posted, held, posted - held);
    }
}
