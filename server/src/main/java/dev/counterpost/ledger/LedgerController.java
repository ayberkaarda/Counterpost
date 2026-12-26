package dev.counterpost.ledger;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Money;
import dev.counterpost.idempotency.IdempotencyKey;
import dev.counterpost.idempotency.IdempotentRequests;
import dev.counterpost.web.Page;
import dev.counterpost.web.PlainText;
import dev.counterpost.web.ValidCurrency;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.function.Supplier;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
class LedgerController {

    /** Far above any real payment. The balances themselves are limited by a 64-bit integer. */
    static final long MAX_AMOUNT = 1_000_000_000_000_000L;

    record CashRequest(
            @NotNull @Pattern(regexp = AccountId.FORMAT, message = "not an account ID")
            String accountId,

            @NotNull @Positive @Max(MAX_AMOUNT) Long amount,
            @NotNull @ValidCurrency String currency,
            @Size(min = 1, max = 140) @PlainText String reference) {

        Money money() {
            return Money.of(amount, currency);
        }
    }

    record TransferRequest(
            @NotNull @Pattern(regexp = AccountId.FORMAT, message = "not an account ID")
            String fromAccountId,

            @NotNull @Pattern(regexp = AccountId.FORMAT, message = "not an account ID")
            String toAccountId,

            @NotNull @Positive @Max(MAX_AMOUNT) Long amount,
            @NotNull @ValidCurrency String currency,
            @Size(min = 1, max = 140) @PlainText String reference) {}

    record ReversalRequest(
            @Size(min = 1, max = 140) @PlainText String reference) {}

    private final CashService cash;
    private final TransferService transfers;
    private final Ledger ledger;
    private final BalanceService balances;
    private final Accounts accounts;
    private final IdempotentRequests requests;

    LedgerController(
            CashService cash,
            TransferService transfers,
            Ledger ledger,
            BalanceService balances,
            Accounts accounts,
            IdempotentRequests requests) {
        this.cash = cash;
        this.transfers = transfers;
        this.requests = requests;
        this.ledger = ledger;
        this.balances = balances;
        this.accounts = accounts;
    }

    @PostMapping("/deposits")
    ResponseEntity<PostedTransaction> deposit(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @Valid @RequestBody CashRequest request) {
        return create(
                http,
                key,
                request,
                () -> cash.deposit(new AccountId(request.accountId()), request.money(), request.reference()));
    }

    @PostMapping("/withdrawals")
    ResponseEntity<PostedTransaction> withdraw(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @Valid @RequestBody CashRequest request) {
        return create(
                http,
                key,
                request,
                () -> cash.withdraw(new AccountId(request.accountId()), request.money(), request.reference()));
    }

    @PostMapping("/transfers")
    ResponseEntity<PostedTransaction> transfer(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @Valid @RequestBody TransferRequest request) {
        return create(
                http,
                key,
                request,
                () -> transfers.transfer(
                        new AccountId(request.fromAccountId()),
                        new AccountId(request.toAccountId()),
                        Money.of(request.amount(), request.currency()),
                        request.reference()));
    }

    /** Corrects a deposit, withdrawal or transfer with a new transaction in the opposite direction. */
    @PostMapping("/transactions/{id}/reversals")
    ResponseEntity<PostedTransaction> reverse(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @PathVariable @Pattern(regexp = Ids.TRANSACTION) String id,
            @Valid @RequestBody ReversalRequest request) {
        return create(http, key, request, () -> transfers.reverse(id, request.reference()));
    }

    @GetMapping("/transactions/{id}")
    PostedTransaction transaction(@PathVariable @Pattern(regexp = Ids.TRANSACTION) String id) {
        return ledger.get(id);
    }

    @GetMapping("/accounts/{id}/entries")
    Page<StatementEntry> statement(
            @PathVariable @Pattern(regexp = AccountId.FORMAT) String id,
            @RequestParam(required = false) @Positive Long cursor,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        AccountId account = new AccountId(accounts.get(new AccountId(id)).id());
        long before = cursor == null ? Long.MAX_VALUE : cursor;
        return Page.of(ledger.statement(account, before, limit + 1), limit, StatementEntry::seq);
    }

    /** The balance now, or at a time in the past. */
    @GetMapping("/accounts/{id}/balance")
    BalanceAt balance(
            @PathVariable @Pattern(regexp = AccountId.FORMAT) String id, @RequestParam(required = false) Instant asOf) {
        return balances.balance(new AccountId(id), asOf);
    }

    private ResponseEntity<PostedTransaction> create(
            HttpServletRequest http, String key, Object request, Supplier<PostedTransaction> operation) {
        return requests.create(http, key, request, operation, transaction -> "/v1/transactions/" + transaction.id());
    }
}
