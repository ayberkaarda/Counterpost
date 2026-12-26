package dev.counterpost.ledger;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.Account;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Journal;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Rejection;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Money that moves between customers, and corrections of earlier movements. */
@Service
public class TransferService {

    private final Accounts accounts;
    private final Ledger ledger;

    TransferService(Accounts accounts, Ledger ledger) {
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
        return ledger.post(journal, reference);
    }

    /** Refused if the money is no longer there, or if the transaction was already reversed. */
    @Transactional
    public PostedTransaction reverse(String transactionId, String reference) {
        Journal journal = ledger.get(transactionId).toJournal().reversal();
        Map<AccountId, Account> locked = accounts.lock(
                journal.lines().stream().map(Journal.Line::account).toArray(AccountId[]::new));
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
        return ledger.postReversal(journal, reference, transactionId);
    }
}
