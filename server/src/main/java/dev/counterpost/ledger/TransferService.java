package dev.counterpost.ledger;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.Account;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Journal;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Rejection;
import dev.counterpost.events.EventType;
import dev.counterpost.events.Outbox;
import java.util.Arrays;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Money that moves between customers, and corrections of earlier movements. */
@Service
public class TransferService {

    private final Outbox outbox;
    private final Accounts accounts;
    private final Ledger ledger;

    TransferService(Accounts accounts, Ledger ledger, Outbox outbox) {
        this.outbox = outbox;
        this.accounts = accounts;
        this.ledger = ledger;
    }

    @Transactional
    public PostedTransaction transfer(AccountId from, AccountId to, Money amount, String reference) {
        Journal journal = Journal.transfer(from, to, amount);
        Map<AccountId, Account> locked = accounts.lock(from, to);
        for (Account account : locked.values()) {
            account.requireCustomer();
            account.requireCurrency(amount.currency());
        }
        locked.get(from).requireAvailable(amount);
        return announce(EventType.MONEY_TRANSFERRED, from, ledger.post(Posting.of(journal, reference)));
    }

    /** Refused if the money is no longer there, or if the transaction was already reversed. */
    @Transactional
    public PostedTransaction reverse(String transactionId, String reference) {
        Journal journal = ledger.get(transactionId).toJournal().reversal();
        Map<AccountId, Account> locked = accounts.lock(journal.accounts());
        // Read again under the locks: a concurrent reversal needs the same accounts and is finished by now.
        String reversedBy = ledger.get(transactionId).reversedBy();
        if (reversedBy != null) {
            throw new Rejection(
                    Rejection.Code.ALREADY_REVERSED,
                    "Transaction %s was already reversed by %s.".formatted(transactionId, reversedBy));
        }
        for (Journal.Line line : journal.lines()) {
            if (!line.amount().isPositive()) {
                locked.get(line.account()).requireAvailable(line.amount().negated());
            }
        }
        // The same key as the event of the original, so that nobody hears of the correction first.
        AccountId key = Arrays.stream(journal.accounts())
                .filter(account -> !account.isSystem())
                .findFirst()
                .orElseThrow();
        return announce(
                EventType.TRANSACTION_REVERSED, key, ledger.post(Posting.reversal(journal, reference, transactionId)));
    }

    private PostedTransaction announce(EventType type, AccountId key, PostedTransaction transaction) {
        outbox.add(type, key.value(), transaction.postedAt(), new MoneyMoved(transaction));
        return transaction;
    }
}
