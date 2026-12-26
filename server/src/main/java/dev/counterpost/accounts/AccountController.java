package dev.counterpost.accounts;

import dev.counterpost.domain.AccountId;
import dev.counterpost.web.Page;
import dev.counterpost.web.ValidCurrency;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.Currency;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/accounts")
class AccountController {

    record OpenAccountRequest(
            @NotNull
            @Pattern(
                    regexp = "(?!SYS-)" + AccountId.FORMAT,
                    message = "3 to 32 capital letters, digits or hyphens, and not starting with SYS-")
            String id,

            @NotNull @ValidCurrency String currency,
            @NotBlank @Size(max = 100) String name) {}

    private final Accounts accounts;

    AccountController(Accounts accounts) {
        this.accounts = accounts;
    }

    @PostMapping
    ResponseEntity<AccountView> open(@jakarta.validation.Valid @RequestBody OpenAccountRequest request) {
        AccountView account = accounts.open(
                new AccountId(request.id()),
                Currency.getInstance(request.currency()),
                request.name().strip());
        return ResponseEntity.created(URI.create("/v1/accounts/" + account.id()))
                .body(account);
    }

    @GetMapping
    Page<AccountView> list(
            @RequestParam(defaultValue = "") @Size(max = 32) String cursor,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return Page.of(accounts.list(cursor, limit + 1), limit, AccountView::id);
    }

    @GetMapping("/{id}")
    AccountView get(@PathVariable @Pattern(regexp = AccountId.FORMAT) String id) {
        return accounts.get(new AccountId(id));
    }
}
