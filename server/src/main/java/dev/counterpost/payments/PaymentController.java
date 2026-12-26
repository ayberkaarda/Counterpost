package dev.counterpost.payments;

import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Payment;
import dev.counterpost.idempotency.IdempotencyKey;
import dev.counterpost.idempotency.IdempotentRequests;
import dev.counterpost.ledger.LedgerController;
import dev.counterpost.web.ApiException;
import dev.counterpost.web.Ids;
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
import java.time.Duration;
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
@RequestMapping("/v1/payments")
class PaymentController {

    private static final long DEFAULT_VALIDITY = 7 * 24 * 3600;
    private static final long MAX_VALIDITY = 30 * 24 * 3600;

    /** @param validForSeconds how long the money stays on hold; 7 days if absent */
    record AuthorizeRequest(
            @NotNull @Pattern(regexp = AccountId.FORMAT, message = "not an account ID")
            String payerAccountId,

            @NotNull @Pattern(regexp = AccountId.FORMAT, message = "not an account ID")
            String payeeAccountId,

            @NotNull @Positive @Max(LedgerController.MAX_AMOUNT)
            Long amount,

            @NotNull @ValidCurrency String currency,
            @Positive @Max(MAX_VALIDITY) Long validForSeconds,
            @Size(min = 1, max = 140) @PlainText String reference) {}

    /** @param amount the part to capture; all of it if absent */
    record CaptureRequest(
            @Positive @Max(LedgerController.MAX_AMOUNT) Long amount) {}

    record VoidRequest() {}

    record RefundRequest(
            @NotNull @Positive @Max(LedgerController.MAX_AMOUNT)
            Long amount,

            @Size(min = 1, max = 140) @PlainText String reference) {}

    private final PaymentService service;
    private final PaymentStore payments;
    private final IdempotentRequests requests;

    PaymentController(PaymentService service, PaymentStore payments, IdempotentRequests requests) {
        this.service = service;
        this.payments = payments;
        this.requests = requests;
    }

    /** Puts money of the payer on hold. */
    @PostMapping
    ResponseEntity<PaymentView> authorize(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @Valid @RequestBody AuthorizeRequest request) {
        long validity = request.validForSeconds() == null ? DEFAULT_VALIDITY : request.validForSeconds();
        return create(
                http,
                key,
                request,
                () -> service.authorize(
                        new AccountId(request.payerAccountId()),
                        new AccountId(request.payeeAccountId()),
                        Money.of(request.amount(), request.currency()),
                        Duration.ofSeconds(validity),
                        request.reference()));
    }

    /** Pays the payee. A payment is captured once; what is not captured is released. */
    @PostMapping("/{id}/captures")
    ResponseEntity<PaymentView> capture(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @PathVariable @Pattern(regexp = Ids.PAYMENT) String id,
            @Valid @RequestBody CaptureRequest request) {
        return create(http, key, request, () -> service.capture(id, request.amount()));
    }

    /** Gives the whole hold back to the payer. */
    @PostMapping("/{id}/void")
    ResponseEntity<PaymentView> voidPayment(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @PathVariable @Pattern(regexp = Ids.PAYMENT) String id,
            @Valid @RequestBody VoidRequest request) {
        return create(http, key, request, () -> service.voidPayment(id));
    }

    /** Returns captured money to the payer, in one or more parts. */
    @PostMapping("/{id}/refunds")
    ResponseEntity<PaymentView> refund(
            HttpServletRequest http,
            @RequestHeader(IdempotencyKey.HEADER) @Pattern(regexp = IdempotencyKey.FORMAT) String key,
            @PathVariable @Pattern(regexp = Ids.PAYMENT) String id,
            @Valid @RequestBody RefundRequest request) {
        return create(http, key, request, () -> service.refund(id, request.amount(), request.reference()));
    }

    /**
     * Payments, newest first. {@code account} finds those where it pays or is paid, {@code payer} only those
     * that it pays.
     */
    @GetMapping
    Page<PaymentView> list(
            @RequestParam(required = false) @Pattern(regexp = AccountId.FORMAT) String account,
            @RequestParam(required = false) @Pattern(regexp = AccountId.FORMAT) String payer,
            @RequestParam(required = false) Payment.Status status,
            @RequestParam(required = false) @Positive Long cursor,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        long before = cursor == null ? Long.MAX_VALUE : cursor;
        return Page.of(payments.list(account, payer, status, before, limit + 1), limit, PaymentStore.Row::seq)
                .map(PaymentStore.Row::payment);
    }

    @GetMapping("/{id}")
    PaymentView get(@PathVariable @Pattern(regexp = Ids.PAYMENT) String id) {
        return payments.find(id).orElseThrow(() -> ApiException.notFound("payment", id));
    }

    /** Every step of the payment with the request that caused it. */
    @GetMapping("/{id}/timeline")
    Timeline timeline(@PathVariable @Pattern(regexp = Ids.PAYMENT) String id) {
        return service.timeline(id);
    }

    private ResponseEntity<PaymentView> create(
            HttpServletRequest http, String key, Object request, Supplier<PaymentView> operation) {
        return requests.create(http, key, request, operation, payment -> "/v1/payments/" + payment.id());
    }
}
