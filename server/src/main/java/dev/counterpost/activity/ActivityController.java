package dev.counterpost.activity;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.AccountId;
import dev.counterpost.web.ApiException;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ActivityController {

    private static final int MAX_DAYS = 366;

    private final ActivityProjection projection;
    private final Accounts accounts;

    ActivityController(ActivityProjection projection, Accounts accounts) {
        this.projection = projection;
        this.accounts = accounts;
    }

    /** Daily totals from a read model that follows the ledger with a short delay. Days without entries are left out. */
    @GetMapping("/v1/accounts/{id}/activity")
    List<DailyActivity> activity(
            @PathVariable @Pattern(regexp = AccountId.FORMAT) String id,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to) {
        if (to.isBefore(from) || !to.isBefore(from.plusDays(MAX_DAYS))) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "invalid_period", "The period must have 1 to " + MAX_DAYS + " days.");
        }
        AccountId account = new AccountId(accounts.get(new AccountId(id)).id());
        return projection.between(account, from, to);
    }
}
