package dev.counterpost.ledger;

import static dev.counterpost.Api.cash;
import static dev.counterpost.Api.expect;
import static dev.counterpost.Api.transfer;
import static org.assertj.core.api.Assertions.assertThat;

import dev.counterpost.Api;
import dev.counterpost.Api.Response;
import dev.counterpost.Infrastructure;
import dev.counterpost.IntegrationTest;
import dev.counterpost.LedgerInvariants;
import dev.counterpost.Parallel;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class TransferTest {

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MeterRegistry metrics;

    @Test
    void movesMoneyBetweenCustomers() {
        String alice = api.account("EUR", 100_00);
        String bob = api.account("EUR", 0);
        Response transfer = expect(201, api.send("/v1/transfers", transfer(alice, bob, 40_00, "EUR")));
        assertThat(transfer.text("kind")).isEqualTo("TRANSFER");
        assertThat(api.available(alice)).isEqualTo(60_00);
        assertThat(api.available(bob)).isEqualTo(40_00);
    }

    @Test
    void refusesWhatTheRulesForbid() {
        String alice = api.account("EUR", 100_00);
        String bob = api.account("EUR", 0);
        String usd = api.account("USD", 0);
        assertThat(refusal(transfer(alice, bob, 100_01, "EUR"))).isEqualTo("insufficient_funds");
        assertThat(refusal(transfer(alice, alice, 1, "EUR"))).isEqualTo("same_account");
        assertThat(refusal(transfer(alice, usd, 1, "EUR"))).isEqualTo("currency_mismatch");
        assertThat(refusal(transfer(alice, bob, 1, "USD"))).isEqualTo("currency_mismatch");
        assertThat(refusal(transfer("SYS-SETTLE-EUR", bob, 1, "EUR"))).isEqualTo("system_account");
        expect(404, api.send("/v1/transfers", transfer(alice, "NOBODY", 1, "EUR")));
        assertThat(api.available(alice)).isEqualTo(100_00);
    }

    /** Small set of accounts, both directions at once: this is where lost updates and deadlocks would show. */
    @Test
    void aThousandConcurrentTransfersKeepTheTotalAndOverdrawNobody() throws Exception {
        List<String> accounts =
                IntStream.range(0, 5).mapToObj(i -> api.account("EUR", 100_00)).toList();
        Random random = new Random(20_26);
        List<Callable<Response>> transfers = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            List<String> pair = new ArrayList<>(accounts);
            Collections.shuffle(pair, random);
            Map<String, Object> body = transfer(pair.get(0), pair.get(1), 1 + random.nextInt(90_00), "EUR");
            transfers.add(() -> api.sendUntilAnswered("/v1/transfers", body));
        }

        double conflicts = conflicts();
        List<Response> responses = Parallel.run(transfers);

        // Retries would hide a wrong lock order, so there must not have been any.
        assertThat(conflicts()).as("deadlocks").isEqualTo(conflicts);
        assertThat(responses).extracting(Response::status).containsOnly(201, 422);
        assertThat(responses)
                .filteredOn(response -> response.status() == 422)
                .extracting(response -> response.text("code"))
                .containsOnly("insufficient_funds");
        assertThat(accounts.stream().mapToLong(api::available).sum()).isEqualTo(500_00);
        assertThat(accounts)
                .allSatisfy(account -> assertThat(api.available(account)).isNotNegative());
        LedgerInvariants.check(jdbc);
    }

    @Test
    void concurrentWithdrawalsCannotSpendTheSameMoney() throws Exception {
        String account = api.account("EUR", 100_00);
        List<Response> responses =
                Parallel.run(Collections.nCopies(20, () -> api.send("/v1/withdrawals", cash(account, 30_00, "EUR"))));
        assertThat(responses).filteredOn(response -> response.status() == 201).hasSize(3);
        assertThat(api.available(account)).isEqualTo(10_00);
        LedgerInvariants.check(jdbc);
    }

    @Test
    void reversalPutsTheMoneyBackOnce() {
        String alice = api.account("EUR", 100_00);
        String bob = api.account("EUR", 0);
        String original = expect(201, api.send("/v1/transfers", transfer(alice, bob, 40_00, "EUR")))
                .text("id");

        Response reversal = expect(201, reverse(original));
        assertThat(reversal.text("reverses")).isEqualTo(original);
        assertThat(api.read("/v1/transactions/" + original).text("reversedBy")).isEqualTo(reversal.text("id"));
        assertThat(api.available(alice)).isEqualTo(100_00);
        assertThat(api.available(bob)).isZero();

        assertThat(expect(422, reverse(original)).text("code")).isEqualTo("already_reversed");
        assertThat(expect(422, reverse(reversal.text("id"))).text("code")).isEqualTo("not_reversible");
        expect(404, reverse("txn_0000000000000000"));
        LedgerInvariants.check(jdbc);
    }

    @Test
    void concurrentReversalsOfOneTransactionGiveOneReversal() throws Exception {
        String alice = api.account("EUR", 100_00);
        // Enough money left on both sides, so that only the rule itself can stop a second reversal.
        String bob = api.account("EUR", 1000_00);
        String original = expect(201, api.send("/v1/transfers", transfer(alice, bob, 10_00, "EUR")))
                .text("id");
        List<Response> responses = Parallel.run(Collections.nCopies(20, () -> reverse(original)));
        assertThat(responses).filteredOn(response -> response.status() == 201).hasSize(1);
        assertThat(responses).extracting(Response::status).containsOnly(201, 422);
        assertThat(api.available(alice)).isEqualTo(100_00);
    }

    @Test
    void aReversalCannotOverdrawTheCustomer() {
        String alice = api.account("EUR", 0);
        String deposit =
                expect(201, api.send("/v1/deposits", cash(alice, 50_00, "EUR"))).text("id");
        expect(201, api.send("/v1/withdrawals", cash(alice, 20_00, "EUR")));
        assertThat(expect(422, reverse(deposit)).text("code")).isEqualTo("insufficient_funds");
        assertThat(api.available(alice)).isEqualTo(30_00);
    }

    /** Someone else holds the row for too long: the client gets a clear answer and the key stays usable. */
    @Test
    void aLockTimeoutIsReportedAsBusyAndChangesNothing() throws Exception {
        String alice = api.account("EUR", 100_00);
        String bob = api.account("EUR", 0);
        Map<String, Object> body = transfer(alice, bob, 10_00, "EUR");
        try (var connection =
                        DriverManager.getConnection(Infrastructure.database().getJdbcUrl(), "counterpost_app", "app");
                var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("select 1 from account where id = '" + alice + "' for update");
            Response busy = expect(503, api.send("lock-timeout", "/v1/transfers", body));
            assertThat(busy.text("code")).isEqualTo("busy");
            assertThat(busy.raw().getResponse().getHeader("Retry-After")).isEqualTo("1");
            connection.rollback();
        }
        assertThat(expect(201, api.send("lock-timeout", "/v1/transfers", body)).replayed())
                .isFalse();
        assertThat(api.available(alice)).isEqualTo(90_00);
    }

    private double conflicts() {
        return metrics.get("counterpost.transaction.conflicts").counter().count();
    }

    private String refusal(Map<String, Object> body) {
        return expect(422, api.send("/v1/transfers", body)).text("code");
    }

    private Response reverse(String transaction) {
        return api.send("/v1/transactions/" + transaction + "/reversals", Map.of());
    }
}
