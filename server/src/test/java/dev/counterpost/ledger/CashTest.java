package dev.counterpost.ledger;

import static dev.counterpost.Api.cash;
import static dev.counterpost.Api.expect;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.counterpost.Api;
import dev.counterpost.Api.Response;
import dev.counterpost.Infrastructure;
import dev.counterpost.IntegrationTest;
import dev.counterpost.LedgerInvariants;
import dev.counterpost.web.Ids;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class CashTest {

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

    @Test
    void depositCreditsTheCustomerAndDebitsSettlement() {
        String account = api.account("EUR", 0);
        Response deposit = expect(201, api.send("/v1/deposits", cash(account, 250_00, "EUR")));

        assertThat(deposit.text("id")).matches("txn_[0-9A-Z]{16}");
        assertThat(deposit.raw().getResponse().getHeader("Location"))
                .isEqualTo("/v1/transactions/" + deposit.text("id"));
        assertThat(deposit.body().path("entries"))
                .extracting(e ->
                        e.path("accountId").asString() + " " + e.path("amount").asLong())
                .containsExactly("SYS-SETTLE-EUR -25000", account + " 25000");
        assertThat(api.read("/v1/transactions/" + deposit.text("id")).body()).isEqualTo(deposit.body());
        assertThat(api.read("/v1/accounts/" + account).number("available")).isEqualTo(250_00);
        LedgerInvariants.check(jdbc);
    }

    @Test
    void withdrawalStopsAtTheAvailableBalance() {
        String account = api.account("EUR", 100_00);
        Response refused = expect(422, api.send("/v1/withdrawals", cash(account, 100_01, "EUR")));
        assertThat(refused.text("code")).isEqualTo("insufficient_funds");
        assertThat(refused.raw().getResponse().getContentType()).startsWith("application/problem+json");

        expect(201, api.send("/v1/withdrawals", cash(account, 100_00, "EUR")));
        assertThat(api.read("/v1/accounts/" + account).number("available")).isZero();
        LedgerInvariants.check(jdbc);
    }

    @Test
    void refusesAnotherCurrencySystemAccountsAndUnknownAccounts() {
        String account = api.account("EUR", 100_00);
        assertThat(expect(422, api.send("/v1/deposits", cash(account, 1, "USD")))
                        .text("code"))
                .isEqualTo("currency_mismatch");
        assertThat(expect(422, api.send("/v1/deposits", cash("SYS-SETTLE-EUR", 1, "EUR")))
                        .text("code"))
                .isEqualTo("system_account");
        assertThat(expect(404, api.send("/v1/deposits", cash("NOBODY", 1, "EUR")))
                        .text("code"))
                .isEqualTo("not_found");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "'{\"accountId\":\"A-1\",\"amount\":10.5,\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":\"10\",\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":0,\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":-5,\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":1000000000000001,\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":99999999999999999999,\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":5,\"currency\":\"ZZZ\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":5,\"currency\":\"eur\"}'",
                "'{\"accountId\":\"a b\",\"amount\":5,\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":5,\"currency\":\"EUR\",\"extra\":1}'",
                "'{\"accountId\":\"A-1\",\"amount\":5,\"amount\":6,\"currency\":\"EUR\"}'",
                "'{\"accountId\":\"A-1\",\"amount\":5,\"currency\":\"EUR\",\"reference\":\"a\\u0000b\"}'",
                "'{'"
            })
    void refusesInvalidRequests(String body) {
        Response response = expect(400, api.send("/v1/deposits", body));
        assertThat(response.text("code")).isNotEmpty();
        assertThat(response.raw().getResponse().getContentType()).startsWith("application/problem+json");
    }

    @Test
    void statementPagesThroughEveryEntryOnceNewestFirst() {
        String account = api.account("EUR", 0);
        for (int amount = 1; amount <= 7; amount++) {
            expect(201, api.send("/v1/deposits", cash(account, amount, "EUR")));
        }
        List<Long> amounts = new ArrayList<>();
        String cursor = "";
        do {
            JsonNode page = expect(200, api.read("/v1/accounts/" + account + "/entries?limit=3" + cursor))
                    .body();
            page.path("items").forEach(item -> amounts.add(item.path("amount").asLong()));
            // Entries that arrive while a client is paging do not shift the pages.
            expect(201, api.send("/v1/deposits", cash(account, 100, "EUR")));
            cursor = page.path("nextCursor").isNull()
                    ? null
                    : "&cursor=" + page.path("nextCursor").asString();
        } while (cursor != null);
        assertThat(amounts).containsExactly(7L, 6L, 5L, 4L, 3L, 2L, 1L);
    }

    @Test
    void balanceAsOfAPastTimeIgnoresLaterEntries() {
        String account = api.account("EUR", 100_00);
        Instant before = Instant.parse(
                expect(200, api.read("/v1/accounts/" + account + "/balance")).text("asOf"));
        expect(201, api.send("/v1/withdrawals", cash(account, 30_00, "EUR")));

        assertThat(api.read("/v1/accounts/" + account + "/balance?asOf={at}", before)
                        .number("posted"))
                .isEqualTo(100_00);
        assertThat(api.read("/v1/accounts/" + account + "/balance").number("posted"))
                .isEqualTo(70_00);
        assertThat(api.read("/v1/accounts/" + account + "/balance?asOf=2020-01-01T00:00:00Z")
                        .number("posted"))
                .isZero();
        assertThat(expect(400, api.read("/v1/accounts/" + account + "/balance?asOf=2999-01-01T00:00:00Z"))
                        .text("code"))
                .isEqualTo("as_of_in_future");
    }

    @Test
    void statementAsOfAPastTimeMakesUpTheBalanceAtThatTime() {
        String account = api.account("EUR", 100_00);
        expect(201, api.send("/v1/withdrawals", cash(account, 30_00, "EUR")));
        String path = "/v1/accounts/" + account + "/entries";
        // The time of an entry, to the microsecond, includes that entry and nothing after it.
        Instant withdrawn = Instant.parse(
                expect(200, api.read(path)).body().at("/items/0/postedAt").asString());
        expect(201, api.send("/v1/deposits", cash(account, 5_00, "EUR")));

        assertThat(expect(200, api.read(path + "?asOf={at}", withdrawn)).body().path("items"))
                .extracting(entry -> entry.path("amount").asLong())
                .containsExactly(-30_00L, 100_00L);
        assertThat(expect(200, api.read(path + "?asOf={at}", withdrawn.minusNanos(1_000)))
                        .body()
                        .path("items"))
                .extracting(entry -> entry.path("amount").asLong())
                .containsExactly(100_00L);
        Response first = expect(200, api.read(path + "?limit=1&asOf={at}", withdrawn));
        assertThat(expect(200, api.read(path + "?limit=1&asOf={at}&cursor=" + first.text("nextCursor"), withdrawn))
                        .body()
                        .at("/items/0/amount")
                        .asLong())
                .isEqualTo(100_00);
        assertThat(expect(400, api.read(path + "?asOf=2999-01-01T00:00:00Z")).text("code"))
                .isEqualTo("as_of_in_future");
    }

    @Test
    void accountIdsAreUniqueAndListedInOrder() {
        String account = api.account("EUR", 0);
        assertThat(expect(409, api.send("/v1/accounts", Map.of("id", account, "currency", "EUR", "name", "again")))
                        .text("code"))
                .isEqualTo("account_exists");
        expect(400, api.send("/v1/accounts", Map.of("id", "SYS-MINE", "currency", "EUR", "name", "x")));
        assertThat(expect(200, api.read("/v1/accounts?limit=200")).body().path("items"))
                .extracting(item -> item.path("id").asString())
                .contains(account)
                .isSorted();
    }

    @Test
    void refusesCursorsAndIdsThatCannotExist() {
        expect(400, api.read("/v1/accounts?cursor={cursor}", "\u0000"));
        expect(400, api.read("/v1/transactions/{id}", "\u0000"));
        expect(404, api.read("/v1/transactions/txn_0000000000000000"));
    }

    /** A writer that is at work must be waited for, because it may still post before the requested time. */
    @Test
    void balanceAsOfNowWaitsForAnOpenTransaction() throws Exception {
        String account = api.account("EUR", 100_00);
        String id = Ids.next("txn");
        try (var connection =
                        DriverManager.getConnection(Infrastructure.database().getJdbcUrl(), "counterpost_app", "app");
                var statement = connection.createStatement();
                var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            connection.setAutoCommit(false);
            statement.execute("""
                    insert into ledger_transaction (id, kind, currency, posted_at)
                    values ('%1$s', 'DEPOSIT', 'EUR', clock_timestamp() + interval '1 microsecond');
                    insert into ledger_entry (transaction_id, account_id, currency, amount)
                    values ('%1$s', '%2$s', 'EUR', 5), ('%1$s', 'SYS-SETTLE-EUR', 'EUR', -5)
                    """.formatted(id, account));
            Future<Response> balance = threads.submit(() -> api.read("/v1/accounts/" + account + "/balance"));
            await().until(() -> jdbc.sql("select count(*) from pg_stat_activity where wait_event_type = 'Lock'")
                            .query(Integer.class)
                            .single()
                    > 0);
            assertThat(balance.isDone()).isFalse();
            connection.commit();
            assertThat(balance.get().number("posted")).isEqualTo(100_05);
        }
    }

    @Test
    void aBalanceBeyondTheStorableRangeIsRefused() throws Exception {
        String rich = api.account("CHF", 0);
        String other = api.account("CHF", 0);
        String id = Ids.next("txn");
        try (var connection =
                        DriverManager.getConnection(Infrastructure.database().getJdbcUrl(), "counterpost_app", "app");
                var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("""
                    insert into ledger_transaction (id, kind, currency, posted_at)
                    values ('%1$s', 'DEPOSIT', 'CHF', clock_timestamp());
                    insert into ledger_entry (transaction_id, account_id, currency, amount)
                    values ('%1$s', '%2$s', 'CHF', %3$d), ('%1$s', 'SYS-SETTLE-CHF', 'CHF', -%3$d)
                    """.formatted(id, rich, (1L << 53) - 1 - 10));
            connection.commit();
        }
        Response refused = expect(422, api.send("chf-limit", "/v1/deposits", cash(other, 100, "CHF")));
        assertThat(refused.text("code")).isEqualTo("balance_limit_exceeded");
        assertThat(api.available(other)).isZero();

        // The refusal is the answer to this key, even when there is room again.
        expect(201, api.send("/v1/withdrawals", cash(rich, 1_000, "CHF")));
        assertThat(expect(422, api.send("chf-limit", "/v1/deposits", cash(other, 100, "CHF")))
                        .replayed())
                .isTrue();
    }
}
