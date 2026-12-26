package dev.counterpost.balances;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.AccountId;
import dev.counterpost.ledger.Ledger;
import dev.counterpost.payments.PaymentService;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Balances at a point in time. */
@Service
class BalanceService {

    private final Accounts accounts;
    private final Ledger ledger;
    private final PaymentService payments;

    BalanceService(Accounts accounts, Ledger ledger, PaymentService payments) {
        this.accounts = accounts;
        this.ledger = ledger;
        this.payments = payments;
    }

    /** The balance at {@code asOf}, or now if it is null. The same question about the past always has the same answer. */
    @Transactional
    public BalanceAt balance(AccountId id, Instant asOf) {
        String currency = accounts.get(id).currency();
        Instant at = accounts.requireClosedUntil(id, asOf);
        long posted = ledger.postedAt(id, at);
        long held = payments.heldAt(id, at);
        return new BalanceAt(id.value(), currency, at, posted, held, posted - held);
    }
}
