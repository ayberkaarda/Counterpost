package dev.counterpost.payments;

import static dev.counterpost.Api.cash;
import static dev.counterpost.Api.expect;
import static dev.counterpost.Api.payment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import dev.counterpost.Api;
import dev.counterpost.Api.Response;
import dev.counterpost.IntegrationTest;
import dev.counterpost.LedgerInvariants;
import dev.counterpost.Parallel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class PaymentTest {

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    private String payer;
    private String payee;

    @BeforeEach
    void accounts() {
        payer = api.account("EUR", 500_00);
        payee = api.account("EUR", 0);
    }

    @AfterEach
    void ledgerIsConsistent() {
        LedgerInvariants.check(jdbc);
    }

    @Test
    void aHoldLowersAvailableButNotPosted() {
        Response held = authorize(180_00);
        assertThat(held.text("status")).isEqualTo("AUTHORIZED");
        assertBalance(payer, 500_00, 180_00);
        assertBalance(payee, 0, 0);

        assertThat(expect(422, api.send("/v1/withdrawals", cash(payer, 320_01, "EUR")))
                        .text("code"))
                .isEqualTo("insufficient_funds");
        assertThat(expect(422, api.send("/v1/payments", payment(payer, payee, 320_01, "EUR")))
                        .text("code"))
                .isEqualTo("insufficient_funds");
        expect(201, api.send("/v1/withdrawals", cash(payer, 320_00, "EUR")));
    }

    @Test
    void aPartialCapturePaysThePayeeAndReleasesTheRest() {
        String id = authorize(180_00).text("id");
        Response captured = expect(201, capture(id, 142_50L));
        assertThat(captured.text("status")).isEqualTo("CAPTURED");
        assertThat(captured.number("captured")).isEqualTo(142_50);
        assertBalance(payer, 357_50, 0);
        assertBalance(payee, 142_50, 0);

        assertThat(expect(422, capture(id, 1L)).text("code")).isEqualTo("payment_not_authorized");
        assertThat(expect(422, voidPayment(id)).text("code")).isEqualTo("payment_not_authorized");
    }

    /** The whole balance is on hold: the capture must not need the money a second time. */
    @Test
    void aFullCaptureWorksWithNothingElseOnTheAccount() {
        String id = authorize(500_00).text("id");
        expect(201, capture(id, null));
        assertBalance(payer, 0, 0);
        assertBalance(payee, 500_00, 0);
    }

    @Test
    void refusesToCaptureMoreThanTheHold() {
        String id = authorize(100_00).text("id");
        assertThat(expect(422, capture(id, 100_01L)).text("code")).isEqualTo("amount_exceeds_hold");
        assertBalance(payer, 500_00, 100_00);
    }

    @Test
    void aVoidGivesTheHoldBack() {
        String id = authorize(180_00).text("id");
        assertThat(expect(201, voidPayment(id)).text("status")).isEqualTo("VOIDED");
        assertBalance(payer, 500_00, 0);
        assertThat(expect(422, capture(id, null)).text("code")).isEqualTo("payment_not_authorized");
    }

    @Test
    void refundsInPartsUpToTheCapture() {
        String id = authorize(180_00).text("id");
        assertThat(expect(422, refund(id, 1)).text("code")).isEqualTo("payment_not_captured");
        expect(201, capture(id, 142_50L));
        assertThat(expect(201, refund(id, 30_00)).number("refundable")).isEqualTo(112_50);
        assertThat(expect(422, refund(id, 112_51)).text("code")).isEqualTo("amount_exceeds_capture");
        expect(201, refund(id, 112_50));
        assertBalance(payer, 500_00, 0);
        assertBalance(payee, 0, 0);
    }

    @Test
    void aRefundNeedsTheMoneyToStillBeThere() {
        String id = authorize(100_00).text("id");
        expect(201, capture(id, null));
        expect(201, api.send("/v1/withdrawals", cash(payee, 60_00, "EUR")));
        assertThat(expect(422, refund(id, 40_01)).text("code")).isEqualTo("insufficient_funds");
        expect(201, refund(id, 40_00));
    }

    @Test
    void capturesAndRefundsAreCorrectedByRefundsOnly() {
        String id = authorize(100_00).text("id");
        expect(201, capture(id, null));
        String transaction = timeline(id).get(1).path("transactionId").asString();
        assertThat(expect(422, api.send("/v1/transactions/" + transaction + "/reversals", Map.of()))
                        .text("code"))
                .isEqualTo("not_reversible");
    }

    @Test
    void anExpiredHoldIsReleasedAndCannotBeCaptured() {
        Map<String, Object> body = new HashMap<>(payment(payer, payee, 180_00, "EUR"));
        body.put("validForSeconds", 1);
        String id = expect(201, api.send("/v1/payments", body)).text("id");
        await().until(() -> api.read("/v1/payments/" + id).text("status").equals("EXPIRED"));
        assertBalance(payer, 500_00, 0);
        assertThat(expect(422, capture(id, null)).text("code")).isEqualTo("payment_not_authorized");
        assertThat(timeline(id).get(1).path("request").isNull()).isTrue();
    }

    @Test
    void onlyOneOfManyCapturesAndVoidsWins() throws Exception {
        String id = authorize(200_00).text("id");
        List<Callable<Response>> attempts = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            attempts.add(() -> capture(id, 150_00L));
            attempts.add(() -> voidPayment(id));
        }
        List<Response> responses = Parallel.run(attempts);
        assertThat(responses).filteredOn(response -> response.status() == 201).hasSize(1);
        assertThat(responses).extracting(Response::status).containsOnly(201, 422);
        boolean captured = api.read("/v1/payments/" + id).text("status").equals("CAPTURED");
        assertBalance(payer, captured ? 350_00 : 500_00, 0);
        assertBalance(payee, captured ? 150_00 : 0, 0);
    }

    @Test
    void concurrentRefundsNeverReturnMoreThanTheCapture() throws Exception {
        String id = authorize(100_00).text("id");
        expect(201, capture(id, null));
        // The payee has other money, so that only the rule of the payment can stop the refunds.
        expect(201, api.send("/v1/deposits", cash(payee, 1000_00, "EUR")));
        List<Response> responses = Parallel.run(Collections.nCopies(20, () -> refund(id, 30_00)));
        assertThat(responses).filteredOn(response -> response.status() == 201).hasSize(3);
        assertLosers(responses, "amount_exceeds_capture");
        assertBalance(payer, 490_00, 0);
    }

    @Test
    void concurrentHoldsCannotReserveTheSameMoney() throws Exception {
        List<Response> responses = Parallel.run(
                Collections.nCopies(20, () -> api.send("/v1/payments", payment(payer, payee, 90_00, "EUR"))));
        assertThat(responses).filteredOn(response -> response.status() == 201).hasSize(5);
        assertLosers(responses, "insufficient_funds");
        assertBalance(payer, 500_00, 450_00);
    }

    @Test
    void theBalanceAsOfEachStepShowsTheHoldOfThatMoment() {
        String id = authorize(180_00).text("id");
        expect(201, capture(id, 142_50L));
        expect(201, refund(id, 30_00));
        List<JsonNode> events = timeline(id);
        for (JsonNode event : events) {
            Response then = expect(
                    200,
                    api.read(
                            "/v1/accounts/" + payer + "/balance?asOf={at}",
                            event.path("occurredAt").asString()));
            JsonNode balances = event.path("payer");
            assertThat(then.number("posted"))
                    .isEqualTo(balances.path("postedAfter").asLong());
            assertThat(then.number("available"))
                    .isEqualTo(balances.path("availableAfter").asLong());
        }
        assertThat(events)
                .extracting(event -> event.path("payer").path("availableAfter").asLong())
                .containsExactly(320_00L, 357_50L, 387_50L);
    }

    @Test
    void theTimelineNamesWhatWasReleasedAndWhatThePayeeKeeps() {
        String id = authorize(180_00).text("id");
        expect(201, capture(id, 142_50L));
        expect(201, refund(id, 30_00));
        expect(201, refund(id, 12_50));
        assertThat(timeline(id))
                .extracting(event -> event.path("released").asLong() + " "
                        + event.path("paid").asLong())
                .containsExactly("0 0", "3750 14250", "0 11250", "0 10000");

        String voided = authorize(50_00).text("id");
        expect(201, api.send("/v1/payments/" + voided + "/void", Map.of()));
        assertThat(timeline(voided).get(1).path("released").asLong()).isEqualTo(50_00);
    }

    @Test
    void theTimelineNamesTheRequestAndCountsItsRepetitions() {
        String id = authorize(180_00).text("id");
        String path = "/v1/payments/" + id + "/captures";
        String key = "capture-" + id;
        expect(201, api.send(key, path, Map.of()));
        assertThat(expect(201, api.send(key, path, Map.of())).replayed()).isTrue();

        List<JsonNode> events = timeline(id);
        assertThat(events).extracting(event -> event.path("type").asString()).containsExactly("AUTHORIZED", "CAPTURED");
        JsonNode request = events.get(1).path("request");
        assertThat(request.path("operation").asString()).isEqualTo("POST " + path);
        assertThat(request.path("idempotencyKey").asString()).isEqualTo(key);
        assertThat(request.path("receivedCount").asInt()).isEqualTo(2);
        assertThat(request.path("status").asInt()).isEqualTo(201);
    }

    @Test
    void listsPaymentsByAccountAndStatusNewestFirst() {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.addFirst(authorize(10_00).text("id"));
        }
        expect(201, voidPayment(ids.get(2)));
        List<String> open = new ArrayList<>();
        String cursor = "";
        while (cursor != null) {
            JsonNode page = expect(200, api.read("/v1/payments?limit=2&status=AUTHORIZED&account=" + payer + cursor))
                    .body();
            page.path("items").forEach(item -> open.add(item.path("id").asString()));
            cursor = page.path("nextCursor").isNull()
                    ? null
                    : "&cursor=" + page.path("nextCursor").asString();
        }
        ids.remove(2);
        assertThat(open).isEqualTo(ids);
        assertThat(api.read("/v1/payments?payer=" + payee).body().path("items").size())
                .isZero();
        assertThat(api.read("/v1/payments?account=" + payee)
                        .body()
                        .path("items")
                        .size())
                .isEqualTo(5);
        expect(400, api.read("/v1/payments?status=OPEN"));
        expect(404, api.read("/v1/payments/pay_0000000000000000"));
    }

    /** The service role cannot make a payment say something that the ledger does not. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "update payment set status = 'CAPTURED', captured = 100, closed_at = clock_timestamp() where id = :id",
                "update payment set refunded = 5 where id = :id",
                "update payment set status = 'EXPIRED', closed_at = 'infinity' where id = :id",
                "update payment set status = 'EXPIRED', closed_at = authorized_at where id = :id",
                "update payment set status = 'EXPIRED', closed_at = clock_timestamp() where id = :id",
                "update payment set status = 'EXPIRED', closed_at = expires_at where id = :id",
                "update payment set status = 'VOIDED', closed_at = authorized_at + interval '1 microsecond' "
                        + "- interval '1 hour' where id = :id"
            })
    void theDatabaseRefusesAPaymentThatDoesNotMatchTheLedger(String sql) {
        String id = authorize(180_00).text("id");
        assertThatThrownBy(() -> transaction.executeWithoutResult(
                        status -> jdbc.sql(sql).param("id", id).update()))
                .isInstanceOf(RuntimeException.class);
        assertBalance(payer, 500_00, 180_00);
    }

    /** Forces the check while the refund has no entries yet, and adds them afterwards. */
    @Test
    void theDatabaseRefusesARefundThatThePaymentDoesNotKnow() {
        String id = authorize(180_00).text("id");
        expect(201, capture(id, null));
        String refund = "txn_" + id.substring(4);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                    insertRefund(id, refund);
                    jdbc.sql("set constraints payment_matches_ledger immediate").update();
                    insertEntry(refund, payee, -30_00);
                    insertEntry(refund, payer, 30_00);
                }))
                .hasStackTraceContaining("the ledger says 18000 and 3000");
        assertBalance(payee, 180_00, 0);
    }

    @Test
    void theDatabaseRefusesARefundThatChargesThePayer() {
        String id = authorize(180_00).text("id");
        expect(201, capture(id, null));
        String refund = "txn_" + id.substring(4);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                    jdbc.sql("update payment set refunded = 30 where id = :id")
                            .param("id", id)
                            .update();
                    insertRefund(id, refund);
                    insertEntry(refund, payer, -30);
                    insertEntry(refund, payee, 30);
                }))
                .hasStackTraceContaining("payment " + id + " says");
    }

    @Test
    void theDatabaseRefusesAHoldBeforeAReportedBalance() {
        String reported = api.read("/v1/accounts/" + payer + "/balance").text("asOf");
        assertThatThrownBy(() -> insertPayment(payee, "timestamptz '" + reported + "'"))
                .hasMessageContaining("closed until after");
        assertThat(api.read("/v1/accounts/" + payer + "/balance?asOf={at}", reported)
                        .number("held"))
                .isZero();
        assertThatThrownBy(() -> insertPayment("SYS-SETTLE-EUR", "clock_timestamp()"))
                .hasMessageContaining("between customers");
    }

    private void insertPayment(String to, String at) {
        jdbc.sql("""
                        insert into payment (id, payer, payee, currency, amount, authorized_at, expires_at)
                        values ('pay_FORGED0000000000', :payer, :payee, 'EUR', 5, %s, now() + interval '1 day')
                        """.formatted(at)).param("payer", payer).param("payee", to).update();
    }

    private void insertRefund(String payment, String refund) {
        jdbc.sql("""
                        insert into ledger_transaction (id, kind, currency, payment_id, posted_at)
                        values (:refund, 'REFUND', 'EUR', :payment, clock_timestamp())
                        """).param("refund", refund).param("payment", payment).update();
    }

    private void insertEntry(String refund, String account, long amount) {
        jdbc.sql("""
                        insert into ledger_entry (transaction_id, account_id, currency, amount)
                        values (:refund, :account, 'EUR', :amount)
                        """)
                .param("refund", refund)
                .param("account", account)
                .param("amount", amount)
                .update();
    }

    private static void assertLosers(List<Response> responses, String code) {
        assertThat(responses).filteredOn(response -> response.status() != 201).allSatisfy(response -> {
            assertThat(response.status()).isEqualTo(422);
            assertThat(response.text("code")).isEqualTo(code);
        });
    }

    @Test
    void theDatabaseRefusesToReopenAClosedPayment() {
        String id = authorize(180_00).text("id");
        expect(201, voidPayment(id));
        assertThatThrownBy(() -> jdbc.sql("update payment set status = 'AUTHORIZED', closed_at = null where id = :id")
                        .param("id", id)
                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("already VOIDED");
    }

    private Response authorize(long amount) {
        return expect(201, api.send("/v1/payments", payment(payer, payee, amount, "EUR")));
    }

    private Response capture(String id, Long amount) {
        return api.send("/v1/payments/" + id + "/captures", amount == null ? Map.of() : Map.of("amount", amount));
    }

    private Response voidPayment(String id) {
        return api.send("/v1/payments/" + id + "/void", Map.of());
    }

    private Response refund(String id, long amount) {
        return api.send("/v1/payments/" + id + "/refunds", Map.of("amount", amount));
    }

    private List<JsonNode> timeline(String id) {
        List<JsonNode> events = new ArrayList<>();
        expect(200, api.read("/v1/payments/" + id + "/timeline"))
                .body()
                .path("events")
                .forEach(events::add);
        return events;
    }

    private void assertBalance(String account, long posted, long held) {
        Response view = expect(200, api.read("/v1/accounts/" + account));
        assertThat(view.number("posted")).as("posted").isEqualTo(posted);
        assertThat(view.number("held")).as("held").isEqualTo(held);
        assertThat(view.number("available")).as("available").isEqualTo(posted - held);
    }
}
