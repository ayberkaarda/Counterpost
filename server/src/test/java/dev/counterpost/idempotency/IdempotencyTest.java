package dev.counterpost.idempotency;

import static dev.counterpost.Api.cash;
import static dev.counterpost.Api.expect;
import static dev.counterpost.Api.transfer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.counterpost.Api;
import dev.counterpost.Api.Response;
import dev.counterpost.Infrastructure;
import dev.counterpost.IntegrationTest;
import dev.counterpost.Parallel;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class IdempotencyTest {

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    IdempotencyStore store;

    private final String key = UUID.randomUUID().toString();

    @Test
    void theSameRequestFiftyTimesInParallelMovesMoneyOnce() throws Exception {
        String alice = api.account("EUR", 100_00);
        String bob = api.account("EUR", 0);
        Map<String, Object> body = transfer(alice, bob, 1_00, "EUR");

        List<Response> responses = Parallel.run(Collections.nCopies(50, () -> api.send(key, "/v1/transfers", body)));

        assertThat(responses).extracting(Response::status).containsOnly(201);
        assertThat(responses)
                .extracting(Response::body)
                .containsOnly(responses.getFirst().body());
        assertThat(responses).filteredOn(response -> !response.replayed()).hasSize(1);
        assertThat(api.available(alice)).isEqualTo(99_00);
        assertThat(api.available(bob)).isEqualTo(1_00);
        assertThat(jdbc.sql("select received_count from idempotency_record where key = :key")
                        .param("key", key)
                        .query(Integer.class)
                        .single())
                .isEqualTo(50);
    }

    @Test
    void aReplayIsIdenticalToTheFirstResponse() throws Exception {
        Map<String, Object> body = Map.of("id", "IDEM-1", "currency", "EUR", "name", "Zoë Ağaoğlu");
        Response first = expect(201, api.send(key, "/v1/accounts", body));
        Response second = expect(201, api.send(key, "/v1/accounts", body));
        assertThat(second.replayed()).isTrue();
        assertThat(second.raw().getResponse().getContentAsByteArray())
                .isEqualTo(first.raw().getResponse().getContentAsByteArray());
        assertThat(second.raw().getResponse().getHeader("Location")).isEqualTo("/v1/accounts/IDEM-1");
        assertThat(second.text("name")).isEqualTo("Zoë Ağaoğlu");
    }

    @Test
    void theSameKeyForAnotherRequestIsRefused() {
        String account = api.account("EUR", 100_00);
        expect(201, api.send(key, "/v1/deposits", cash(account, 1, "EUR")));
        assertThat(expect(422, api.send(key, "/v1/deposits", cash(account, 2, "EUR")))
                        .text("code"))
                .isEqualTo("idempotency_key_reused");
        assertThat(expect(422, api.send(key, "/v1/withdrawals", cash(account, 1, "EUR")))
                        .text("code"))
                .isEqualTo("idempotency_key_reused");
        assertThat(api.available(account)).isEqualTo(100_01);
        // The refused requests leave no trace on the record of the first one.
        assertThat(expect(201, api.send(key, "/v1/deposits", cash(account, 1, "EUR")))
                        .replayed())
                .isTrue();
    }

    @Test
    void formattingDoesNotMakeItAnotherRequest() {
        String account = api.account("EUR", 0);
        expect(201, api.send(key, "/v1/deposits", cash(account, 7, "EUR")));
        String reordered = "{ \"currency\": \"EUR\",\n \"amount\": 7, \"accountId\": \"%s\" }".formatted(account);
        assertThat(expect(201, api.send(key, "/v1/deposits", reordered)).replayed())
                .isTrue();
        assertThat(api.available(account)).isEqualTo(7);
    }

    @Test
    void aRefusalIsRememberedEvenIfItWouldSucceedNow() {
        String account = api.account("EUR", 0);
        Response refused = expect(422, api.send(key, "/v1/withdrawals", cash(account, 5, "EUR")));
        expect(201, api.send("/v1/deposits", cash(account, 5, "EUR")));
        Response again = expect(422, api.send(key, "/v1/withdrawals", cash(account, 5, "EUR")));
        assertThat(again.replayed()).isTrue();
        assertThat(again.body()).isEqualTo(refused.body());
        assertThat(again.raw().getResponse().getContentType()).startsWith("application/problem+json");
        assertThat(api.available(account)).isEqualTo(5);
    }

    @Test
    void anInvalidRequestDoesNotUseUpTheKey() {
        String account = api.account("EUR", 0);
        expect(400, api.send(key, "/v1/deposits", cash(account, -1, "EUR")));
        expect(201, api.send(key, "/v1/deposits", cash(account, 1, "EUR")));
    }

    @Test
    void theKeyIsRequiredAndChecked() {
        String account = api.account("EUR", 0);
        for (String bad : new String[] {"", "with space", "ü", "x".repeat(101)}) {
            expect(400, api.send(bad, "/v1/deposits", cash(account, 1, "EUR")));
        }
        expect(400, api.send(null, "/v1/deposits", cash(account, 1, "EUR")));
        assertThat(api.available(account)).isZero();
    }

    @Test
    void theServiceCannotDropAFreshRecordOrChangeAResponse() {
        String account = api.account("EUR", 0);
        expect(201, api.send(key, "/v1/deposits", cash(account, 1, "EUR")));
        for (String sql : List.of(
                "delete from idempotency_record where key = :key",
                "update idempotency_record set body = 'forged' where key = :key")) {
            assertThatThrownBy(() -> jdbc.sql(sql).param("key", key).update())
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test
    void recordsAreForgottenAfterTheRetentionPeriod() throws Exception {
        String account = api.account("EUR", 0);
        expect(201, api.send(key, "/v1/deposits", cash(account, 1, "EUR")));
        try (var owner = DriverManager.getConnection(
                        Infrastructure.database().getJdbcUrl(), "counterpost_owner", "owner");
                var age = owner.prepareStatement(
                        "update idempotency_record set created_at = created_at - interval '31 days' where key = ?")) {
            age.setString(1, key);
            age.executeUpdate();
        }
        assertThat(store.deleteOlderThan(Duration.ofDays(30))).isEqualTo(1);
        assertThat(expect(201, api.send(key, "/v1/deposits", cash(account, 1, "EUR")))
                        .replayed())
                .isFalse();
    }
}
