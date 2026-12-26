package dev.counterpost.reconciliation;

import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Reconciliation.FileLine;
import dev.counterpost.idempotency.IdempotencyKey;
import dev.counterpost.idempotency.IdempotentRequests;
import dev.counterpost.web.ApiException;
import dev.counterpost.web.Ids;
import dev.counterpost.web.Page;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/reconciliations")
class ReconciliationController {

    private static final int MAX_BYTES = 10 * 1024 * 1024;

    /** What makes two uploads the same request. */
    private record Upload(LocalDate date, String file) {}

    private final ReconciliationService service;
    private final ReconciliationStore store;
    private final IdempotentRequests requests;

    ReconciliationController(ReconciliationService service, ReconciliationStore store, IdempotentRequests requests) {
        this.service = service;
        this.store = store;
        this.requests = requests;
    }

    /** Compares a settlement file with the deposits, withdrawals and their reversals of one UTC day. */
    @PostMapping(consumes = "text/csv")
    @RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "text/csv",
                            schema = @Schema(type = "string"),
                            examples =
                                    @ExampleObject(SettlementFile.HEADER + "\nSTL-1,txn_7Q2M4K8Z0B6T1XWR,20500,EUR")))
    ResponseEntity<ReconciliationView> reconcile(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @RequestParam LocalDate date)
            throws IOException {
        byte[] bytes = http.getInputStream().readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "file_too_large", "The limit is 10 MB.");
        }
        String file = new String(bytes, StandardCharsets.UTF_8);
        List<FileLine> lines = SettlementFile.parse(file);
        Instant until = service.closeDay(date);
        return requests.create(
                http,
                key,
                new Upload(date, file),
                () -> service.reconcile(date, until, file, lines),
                view -> "/v1/reconciliations/" + view.id());
    }

    /** All runs, newest first. */
    @GetMapping
    Page<ReconciliationView> list(
            @RequestParam(required = false) @Positive Long cursor,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        long before = cursor == null ? Long.MAX_VALUE : cursor;
        return Page.of(store.list(before, limit + 1), limit, ReconciliationStore.Row::seq)
                .map(ReconciliationStore.Row::view);
    }

    @GetMapping("/{id}")
    ReconciliationView.Report get(@PathVariable @Pattern(regexp = Ids.RECONCILIATION) String id) {
        ReconciliationView view = store.find(id).orElseThrow(() -> ApiException.notFound("reconciliation", id));
        return new ReconciliationView.Report(view, store.mismatches(id));
    }

    /** Mismatches of one account according to the latest run of each day. */
    @GetMapping("/mismatches")
    List<ReconciliationView.Mismatch> mismatches(
            @RequestParam @Pattern(regexp = AccountId.FORMAT) String account,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return store.currentMismatches(new AccountId(account), limit);
    }
}
