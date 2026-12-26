package dev.counterpost.ledger;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.Account;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Journal;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Rejection;
import dev.counterpost.events.EventType;
import dev.counterpost.events.Outbox;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Money that enters or leaves the system through the settlement account. */
@Service
public class CashService {

    private final Outbox outbox;
    private final Accounts accounts;
    private final Ledger ledger;

    CashService(Accounts accounts, Ledger ledger, Outbox outbox) {
        this.outbox = outbox;
        this.accounts = accounts;
        this.ledger = ledger;
    }

    @Transactional
    public PostedTransaction deposit(AccountId customer, Money amount, String reference) {
        AccountId settlement = Accounts.settlement(amount.currency());
        lockCustomer(customer, settlement, amount);
        return announce(
                EventType.MONEY_DEPOSITED,
                customer,
                ledger.post(Posting.of(Journal.deposit(settlement, customer, amount), reference)));
    }

    @Transactional
    public PostedTransaction withdraw(AccountId customer, Money amount, String reference) {
        AccountId settlement = Accounts.settlement(amount.currency());
        lockCustomer(customer, settlement, amount).requireAvailable(amount);
        return announce(
                EventType.MONEY_WITHDRAWN,
                customer,
                ledger.post(Posting.of(Journal.withdrawal(customer, settlement, amount), reference)));
    }

    private Account lockCustomer(AccountId customer, AccountId settlement, Money amount) {
        if (customer.isSystem()) {
            throw new Rejection(Rejection.Code.SYSTEM_ACCOUNT, "Account " + customer + " belongs to the system.");
        }
        // Checked before locking: without this currency there is no settlement account to lock either.
        accounts.requireCurrency(customer, amount.currency());
        Map<AccountId, Account> locked = accounts.lock(customer, settlement);
        return locked.get(customer);
    }

    private PostedTransaction announce(EventType type, AccountId key, PostedTransaction transaction) {
        outbox.add(type, key.value(), transaction.postedAt(), new MoneyMoved(transaction));
        return transaction;
    }
}
