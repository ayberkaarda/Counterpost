package dev.counterpost.ledger;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Money;
import dev.counterpost.web.Page;
import dev.counterpost.web.ValidCurrency;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
class LedgerController {

    /** Far above any real payment and far below the range of a 64-bit integer, so sums cannot overflow. */
    static final long MAX_AMOUNT = 1_000_000_000_000_000L;

    record CashRequest(
            @NotNull @Pattern(regexp = AccountId.FORMAT, message = "not an account ID")
            String accountId,

            @NotNull @Positive @Max(MAX_AMOUNT) Long amount,
            @NotNull @ValidCurrency String currency,
            @Size(min = 1, max = 140) String reference) {

        Money money() {
            return Money.of(amount, currency);
        }
    }

    private final CashService cash;
    private final Ledger ledger;
    private final BalanceService balances;
    private final Accounts accounts;

    LedgerController(CashService cash, Ledger ledger, BalanceService balances, Accounts accounts) {
        this.cash = cash;
        this.ledger = ledger;
        this.balances = balances;
        this.accounts = accounts;
    }

    @PostMapping("/deposits")
    ResponseEntity<PostedTransaction> deposit(@Valid @RequestBody CashRequest request) {
        return created(cash.deposit(new AccountId(request.accountId()), request.money(), request.reference()));
    }

    @PostMapping("/withdrawals")
    ResponseEntity<PostedTransaction> withdraw(@Valid @RequestBody CashRequest request) {
        return created(cash.withdraw(new AccountId(request.accountId()), request.money(), request.reference()));
    }

    @GetMapping("/transactions/{id}")
    PostedTransaction transaction(@PathVariable String id) {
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

    private static ResponseEntity<PostedTransaction> created(PostedTransaction transaction) {
        return ResponseEntity.created(URI.create("/v1/transactions/" + transaction.id()))
                .body(transaction);
    }
}
