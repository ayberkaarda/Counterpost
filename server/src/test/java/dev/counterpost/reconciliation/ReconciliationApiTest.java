package dev.counterpost.reconciliation;

import static dev.counterpost.Api.cash;
import static dev.counterpost.Api.expect;
import static dev.counterpost.Api.transfer;
import static org.assertj.core.api.Assertions.assertThat;

import dev.counterpost.Api;
import dev.counterpost.Api.Response;
import dev.counterpost.IntegrationTest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class ReconciliationApiTest {

    private static final String HEADER = "line_id,transaction_id,amount,currency\n";

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);

    @Test
    void reportsWhereTheFileAndTheLedgerDisagree() {
        String account = api.account("EUR", 0);
        String good = move("/v1/deposits", account, 100_00);
        String wrong = move("/v1/deposits", account, 250_00);
        String missing = move("/v1/withdrawals", account, 75_00);
        String reversed = move("/v1/deposits", account, 30_00);
        String reversal = expect(201, api.send("/v1/transactions/" + reversed + "/reversals", Map.of()))
                .text("id");
        // Stays inside the ledger, so the settlement file must not mention it.
        String internal = expect(201, api.send("/v1/transfers", transfer(account, api.account("EUR", 0), 1, "EUR")))
                .text("id");
        String file = HEADER
                + "L1," + good + ",10000,EUR\r\n"
                + "L2," + wrong + ",20500,EUR\r\n"
                + "L3," + reversed + ",3000,EUR\r\n"
                + "L4," + reversal + ",-3000,EUR\r\n"
                + "L5,txn_UNKNOWN,-1820,EUR\r\n"
                + "L6," + good + ",10000,EUR\r\n"
                + "L7," + internal + ",1,EUR\r\n";

        Response run = expect(201, api.upload(UUID.randomUUID().toString(), today, file));
        assertThat(run.number("fileLines")).isEqualTo(7);
        assertThat(run.number("matched")).isEqualTo(3);

        List<JsonNode> all = List.copyOf(api.read("/v1/reconciliations/" + run.text("id"))
                .body()
                .path("mismatches")
                .values());
        assertThat(all)
                .filteredOn(m -> !m.path("lineId").isNull())
                .extracting(m -> m.path("lineId").asString() + " "
                        + m.path("kind").asString() + " " + m.path("difference").asLong())
                .containsExactly(
                        "L2 AMOUNT_DIFFERS 4500",
                        "L5 MISSING_IN_LEDGER 1820",
                        "L6 DUPLICATE_LINE -10000",
                        "L7 MISSING_IN_LEDGER -1");
        // Other tests use the same database, so only this account is looked at here.
        assertThat(api.read("/v1/reconciliations/mismatches?account=" + account)
                        .body()
                        .values())
                .extracting(m -> m.path("transactionId").asString() + " "
                        + m.path("kind").asString() + " " + m.path("difference").asLong())
                .containsExactly(
                        wrong + " AMOUNT_DIFFERS 4500",
                        good + " DUPLICATE_LINE -10000",
                        missing + " MISSING_IN_FILE -7500");

        // A corrected file replaces the answer for the day, and the first run stays readable.
        String corrected = HEADER
                + "L1," + good + ",10000,EUR\nL2," + wrong + ",25000,EUR\nL3," + reversed + ",3000,EUR\nL4,"
                + reversal + ",-3000,EUR\nL5," + missing + ",-7500,EUR\n";
        expect(201, api.upload(UUID.randomUUID().toString(), today, corrected));
        assertThat(api.read("/v1/reconciliations/mismatches?account=" + account)
                        .body()
                        .values())
                .isEmpty();
        expect(200, api.read("/v1/reconciliations/" + run.text("id")));
        // Reconciliation reports. It never moves money.
        assertThat(api.available(account)).isEqualTo(100_00 + 250_00 - 75_00 - 1);
    }

    @Test
    void theSameUploadIsCountedOnce() {
        String key = UUID.randomUUID().toString();
        Response first = expect(201, api.upload(key, LocalDate.of(2020, 1, 1), HEADER));
        Response again = expect(201, api.upload(key, LocalDate.of(2020, 1, 1), HEADER));
        assertThat(again.replayed()).isTrue();
        assertThat(again.text("id")).isEqualTo(first.text("id"));
        assertThat(expect(422, api.upload(key, LocalDate.of(2020, 1, 2), HEADER))
                        .text("code"))
                .isEqualTo("idempotency_key_reused");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "id,amount\n",
                HEADER + "L1,txn_1,10.50,EUR\n",
                HEADER + "L1,txn_1,10,XXX\n",
                HEADER + "L1,txn_1,10\n",
                HEADER + "L1,txn_1,10,EUR,x\n",
                HEADER + "\"L1\",txn_1,10,EUR\n",
                HEADER + "L1,txn_1,1000000000000001,EUR\n",
                HEADER + "L1,txn_1,-1000000000000001,EUR\n",
                HEADER + "L1,txn_1,99999999999999999999,EUR\n",
                HEADER + "L1,txn_1,10,EUR\nL1,txn_2,10,EUR\n"
            })
    void refusesABadFileAsAWhole(String file) {
        Response response = expect(400, api.upload(UUID.randomUUID().toString(), LocalDate.of(2020, 1, 1), file));
        assertThat(response.text("code")).isEqualTo("invalid_file");
    }

    @Test
    void acceptsTheLargestAmountsOfTheLedger() {
        String account = api.account("EUR", 0);
        long largest = 1_000_000_000_000_000L;
        String in = move("/v1/deposits", account, largest);
        String out = move("/v1/withdrawals", account, largest);
        String file = HEADER + "L1," + in + "," + largest + ",EUR\nL2," + out + ",-" + largest + ",EUR\n";
        Response run = expect(201, api.upload(UUID.randomUUID().toString(), today, file));
        assertThat(run.number("matched")).isEqualTo(2);
    }

    @Test
    void refusesTooManyLines() {
        Response response = expect(
                400, api.upload(UUID.randomUUID().toString(), LocalDate.of(2020, 1, 1), HEADER + "x\n".repeat(3)));
        assertThat(response.text("detail")).contains("Line 2", "Line 4");
        StringBuilder file = new StringBuilder(HEADER);
        for (int i = 0; i <= SettlementFile.MAX_LINES; i++) {
            file.append('L').append(i).append(",t,1,EUR\n");
        }
        assertThat(expect(400, api.upload(UUID.randomUUID().toString(), LocalDate.of(2020, 1, 1), file.toString()))
                        .text("detail"))
                .contains("more than");
    }

    /** A run that was slow to finish must not hide what a later one has seen. */
    @Test
    void theRunThatCoversMostOfTheDayCounts() {
        String account = api.account("EUR", 0);
        String deposit = move("/v1/deposits", account, 700);
        LocalDate day = LocalDate.of(2019, 5, 1);
        store(day, "2019-05-01T11:00:00Z", "rec_" + "B".repeat(16), account, deposit);
        store(day, "2019-05-01T10:00:00Z", "rec_" + "A".repeat(16), null, null);
        assertThat(api.read("/v1/reconciliations/mismatches?account=" + account)
                        .body()
                        .values())
                .hasSize(1);
    }

    private void store(LocalDate day, String until, String id, String account, String transaction) {
        jdbc.sql("""
                        insert into reconciliation (id, day, covers_until, file_sha256, file_lines, matched, mismatches)
                        values (:id, :day, :until::timestamptz, repeat('0', 64), 0, 0, 0)
                        """).param("id", id).param("day", day).param("until", until).update();
        if (account != null) {
            jdbc.sql("""
                            insert into reconciliation_mismatch
                                   (reconciliation_id, position, kind, transaction_id, account_id, ledger_amount,
                                    ledger_currency)
                            values (:id, 0, 'MISSING_IN_FILE', :transaction, :account, 700, 'EUR')
                            """)
                    .param("id", id)
                    .param("transaction", transaction)
                    .param("account", account)
                    .update();
        }
    }

    @Test
    void refusesADayThatHasNotBegun() {
        assertThat(expect(400, api.upload(UUID.randomUUID().toString(), today.plusDays(2), HEADER))
                        .text("code"))
                .isEqualTo("date_in_future");
    }

    private String move(String path, String account, long amount) {
        return expect(201, api.send(path, cash(account, amount, "EUR"))).text("id");
    }
}
