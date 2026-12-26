package dev.counterpost.payments;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.Account;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Balance;
import dev.counterpost.domain.Journal;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Payment;
import dev.counterpost.domain.Rejection;
import dev.counterpost.ledger.Ids;
import dev.counterpost.ledger.Ledger;
import dev.counterpost.ledger.PostedTransaction;
import dev.counterpost.ledger.Posting;
import dev.counterpost.web.ApiException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Holds, captures, voids, expires and refunds. Locks the payment first and then the accounts in ID order. */
@Service
public class PaymentService {

    private final PaymentStore payments;
    private final Accounts accounts;
    private final Ledger ledger;

    PaymentService(PaymentStore payments, Accounts accounts, Ledger ledger) {
        this.payments = payments;
        this.accounts = accounts;
        this.ledger = ledger;
    }

    /** Holds the amount on the payer's account. Nothing is posted yet. */
    @Transactional
    public PaymentView authorize(AccountId payer, AccountId payee, Money amount, Duration validity, String reference) {
        if (payer.equals(payee)) {
            throw new Rejection(Rejection.Code.SAME_ACCOUNT, "The payer and the payee are both " + payer + ".");
        }
        Map<AccountId, Account> locked = accounts.lock(payer, payee);
        for (Account account : locked.values()) {
            account.requireCustomer();
            account.requireCurrency(amount.currency());
        }
        locked.get(payer).requireAvailable(amount);

        String id = Ids.next("pay");
        Instant now = accounts.nextTime(payer);
        payments.authorize(id, payer, payee, amount, reference, now, now.plus(validity));
        record(id, TimelineEvent.Type.AUTHORIZED, amount, null, now, locked.get(payer));
        return get(id);
    }

    /**
     * Pays the payee and releases the rest of the hold.
     *
     * @param part the amount to capture, or null for all of it
     */
    @Transactional
    public PaymentView capture(String id, Long part) {
        Payment payment = lock(id);
        Map<AccountId, Account> locked = accounts.lock(payment.payer(), payment.payee());
        Instant now = accounts.nextTime(payment.payer(), payment.payee());
        Money amount = part == null
                ? payment.amount()
                : new Money(part, payment.amount().currency());
        payment.requireCapturable(amount, now);

        // The hold ends first, otherwise the entry would need the money a second time.
        payments.close(id, Payment.Status.CAPTURED, amount.minor(), now);
        PostedTransaction transaction = ledger.post(
                Posting.forPayment(Journal.capture(payment.payer(), payment.payee(), amount), null, id, now));
        record(id, TimelineEvent.Type.CAPTURED, amount, transaction.id(), now, locked.get(payment.payer()));
        return get(id);
    }

    /** Gives the whole hold back to the payer. */
    @Transactional
    public PaymentView voidPayment(String id) {
        Payment payment = lock(id);
        release(payment, Payment.Status.VOIDED, TimelineEvent.Type.VOIDED);
        return get(id);
    }

    /** Returns captured money from the payee to the payer, in one or more parts. */
    @Transactional
    public PaymentView refund(String id, long part, String reference) {
        Payment payment = lock(id);
        Money amount = new Money(part, payment.amount().currency());
        payment.requireRefundable(amount);
        Map<AccountId, Account> locked = accounts.lock(payment.payer(), payment.payee());
        locked.get(payment.payee()).requireAvailable(amount);

        Instant now = accounts.nextTime(payment.payer(), payment.payee());
        payments.addRefund(id, amount);
        PostedTransaction transaction = ledger.post(
                Posting.forPayment(Journal.refund(payment.payee(), payment.payer(), amount), reference, id, now));
        record(id, TimelineEvent.Type.REFUNDED, amount, transaction.id(), now, locked.get(payment.payer()));
        return get(id);
    }

    /**
     * Releases a hold that is past its expiry.
     *
     * @return false if somebody else is working on the payment or has closed it
     */
    @Transactional
    public boolean expire(String id) {
        return payments.lockIfOpen(id)
                .map(payment -> {
                    release(payment, Payment.Status.EXPIRED, TimelineEvent.Type.EXPIRED);
                    return true;
                })
                .orElse(false);
    }

    /** The payment and its steps as of the same moment. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Timeline timeline(String id) {
        return new Timeline(get(id), payments.timeline(id));
    }

    /** What the open payments of an account held at a time. The caller must have closed the account until then. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long heldAt(AccountId payer, Instant at) {
        return payments.heldAt(payer, at);
    }

    private void release(Payment payment, Payment.Status status, TimelineEvent.Type type) {
        Account payer = accounts.lock(payment.payer()).get(payment.payer());
        Instant now = accounts.nextTime(payment.payer());
        if (status == Payment.Status.VOIDED) {
            payment.requireOpen(now);
        }
        payments.close(payment.id(), status, 0, now);
        record(payment.id(), type, payment.amount(), null, now, payer);
    }

    private Payment lock(String id) {
        return payments.lock(id).orElseThrow(() -> ApiException.notFound("payment", id));
    }

    private PaymentView get(String id) {
        return payments.find(id).orElseThrow(() -> ApiException.notFound("payment", id));
    }

    private void record(
            String id, TimelineEvent.Type type, Money amount, String transactionId, Instant at, Account payerBefore) {
        Balance after = accounts.lock(payerBefore.id()).get(payerBefore.id()).balance();
        payments.addEvent(id, type, amount, transactionId, at, payerBefore.balance(), after);
    }
}
