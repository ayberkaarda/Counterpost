package dev.counterpost.reconciliation;

import dev.counterpost.accounts.Accounts;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Reconciliation;
import dev.counterpost.domain.Reconciliation.FileLine;
import dev.counterpost.web.ApiException;
import dev.counterpost.web.Hashes;
import dev.counterpost.web.Ids;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReconciliationService {

    private final ReconciliationStore store;
    private final Accounts accounts;

    ReconciliationService(ReconciliationStore store, Accounts accounts) {
        this.store = store;
        this.accounts = accounts;
    }

    /**
     * Makes the settlement accounts final for the day, or up to now if the day is not over. A transaction of its own, so
     * that deposits and withdrawals do not wait for the comparison.
     *
     * @return the time up to which they are final
     */
    @Transactional
    public Instant closeDay(LocalDate day) {
        Instant end = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().minus(1, ChronoUnit.MICROS);
        Instant start = day.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant now = accounts.now();
        if (start.isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "date_in_future", "The date is in the future.");
        }
        Instant until = end.isBefore(now) ? end : now;
        for (AccountId account : accounts.system()) {
            if (accounts.closeUntil(account, until).isEmpty()) {
                throw new IllegalStateException("Could not close " + account + " until " + until);
            }
        }
        return until;
    }

    @Transactional
    public ReconciliationView reconcile(LocalDate day, Instant until, String file, List<FileLine> lines) {
        Instant start = day.atStartOfDay(ZoneOffset.UTC).toInstant();
        Reconciliation result = Reconciliation.compare(store.movements(start, until), lines);
        String id = Ids.next("rec");
        store.add(id, day, until, Hashes.sha256(file), lines.size(), result);
        return store.find(id).orElseThrow();
    }
}
