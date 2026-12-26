package dev.counterpost.balances;

import dev.counterpost.domain.AccountId;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BalanceController {

    private final BalanceService balances;

    BalanceController(BalanceService balances) {
        this.balances = balances;
    }

    /** The balance now, or at a time in the past. */
    @GetMapping("/v1/accounts/{id}/balance")
    BalanceAt balance(
            @PathVariable @Pattern(regexp = AccountId.FORMAT) String id, @RequestParam(required = false) Instant asOf) {
        return balances.balance(new AccountId(id), asOf);
    }
}
