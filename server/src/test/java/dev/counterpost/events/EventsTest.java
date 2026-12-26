package dev.counterpost.events;

import static dev.counterpost.Api.cash;
import static dev.counterpost.Api.expect;
import static dev.counterpost.Api.payment;
import static dev.counterpost.Api.transfer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.counterpost.Api;
import dev.counterpost.Infrastructure;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import({Infrastructure.class, Api.class})
class EventsTest {

    private static final String TOPIC = "counterpost.events";

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JsonMapper json;

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", Broker::address);
    }

    @Test
    void announcesEachStepOfAPaymentInOrderAndRecordsItsPlaceInKafka() {
        String payer = api.account("EUR", 500_00);
        String payee = api.account("EUR", 0);
        String id = expect(201, api.send("/v1/payments", payment(payer, payee, 180_00, "EUR")))
                .text("id");
        expect(201, api.send("/v1/payments/" + id + "/captures", Map.of("amount", 142_50)));
        expect(201, api.send("/v1/payments/" + id + "/refunds", Map.of("amount", 30_00)));
        awaitPublished();

        List<ConsumerRecord<String, String>> records = Broker.readAll(TOPIC).stream()
                .filter(record -> id.equals(record.key()))
                .toList();
        assertThat(records)
                .extracting(record -> json.readTree(record.value()).path("type").asString())
                .containsExactly("PaymentAuthorized", "PaymentCaptured", "HoldReleased", "PaymentRefunded");
        JsonNode released = json.readTree(records.get(2).value());
        assertThat(released.path("data").path("amount").asLong()).isEqualTo(37_50);

        JsonNode capture = api.read("/v1/payments/" + id + "/timeline")
                .body()
                .path("events")
                .get(1);
        assertThat(capture.path("events"))
                .extracting(event -> event.path("type").asString() + "@"
                        + event.path("offset").asLong())
                .containsExactly(
                        "PaymentCaptured@" + records.get(1).offset(),
                        "HoldReleased@" + records.get(2).offset());
    }

    @Test
    void theReadModelFollowsTheLedgerAndIgnoresRepeatedEvents() throws Exception {
        String alice = api.account("EUR", 100_00);
        String bob = api.account("EUR", 0);
        expect(201, api.send("/v1/transfers", transfer(alice, bob, 40_00, "EUR")));
        awaitActivity(alice, 100_00, 40_00, 2);
        awaitActivity(bob, 40_00, 0, 1);

        List<ConsumerRecord<String, String>> records = Broker.readAll(TOPIC).stream()
                .filter(record -> alice.equals(record.key()))
                .toList();
        for (ConsumerRecord<String, String> record : records) {
            Broker.send(TOPIC, record.key(), record.value());
        }
        // The same key goes to the same partition, so this deposit is applied after the repetitions.
        expect(201, api.send("/v1/deposits", cash(alice, 1, "EUR")));
        awaitActivity(alice, 100_01, 40_00, 3);
        awaitActivity(bob, 40_00, 0, 1);
    }

    @Test
    void aBadRecordGoesToTheDeadLetterTopicAndDoesNotStopTheRest() throws Exception {
        String account = api.account("EUR", 0);
        awaitPublished();
        Broker.send(TOPIC, account, "not json " + account);
        Broker.send(TOPIC, account, "{\"id\":\"evt_X\"}");
        String incomplete = "{\"id\":\"evt_0000000000000001\",\"type\":\"MoneyDeposited\",\"data\":{}}";
        Broker.send(TOPIC, account, incomplete);
        String unknownType = """
                {"id":"evt_0000000000000002","type":"MoneyDiscussed","data":{"transaction":{"currency":"EUR",
                "postedAt":"2026-01-01T00:00:00Z","entries":[{"accountId":"%s","amount":5}]}}}
                """.formatted(account);
        Broker.send(TOPIC, account, unknownType);
        expect(201, api.send("/v1/deposits", cash(account, 7, "EUR")));
        awaitActivity(account, 7, 0, 1);
        assertThat(Broker.readAll(TOPIC + ".dead"))
                .extracting(ConsumerRecord::value)
                .contains("not json " + account, "{\"id\":\"evt_X\"}", incomplete)
                .doesNotContain(unknownType);
    }

    @Test
    void moneyMovesWhileKafkaIsAwayAndTheEventsFollow() {
        String account = api.account("EUR", 0);
        awaitPublished();
        Broker.pause();
        try {
            for (int i = 0; i < 5; i++) {
                expect(201, api.send("/v1/deposits", cash(account, 10, "EUR")));
            }
            assertThat(api.available(account)).isEqualTo(50);
            assertThat(waiting()).isEqualTo(5);
        } finally {
            Broker.unpause();
        }
        awaitActivity(account, 50, 0, 5);
        assertThat(Broker.readAll(TOPIC).stream()
                        .filter(record -> account.equals(record.key()))
                        .map(record -> json.readTree(record.value()).path("id").asString())
                        .distinct())
                .hasSize(6);
    }

    private void awaitPublished() {
        await().atMost(Duration.ofSeconds(60)).until(() -> waiting() == 0);
    }

    private long waiting() {
        return jdbc.sql("select count(*) from outbox_event where published_at is null")
                .query(Long.class)
                .single();
    }

    private void awaitActivity(String account, long credits, long debits, long entries) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String path = "/v1/accounts/%s/activity?from=%s&to=%s".formatted(account, today.minusDays(1), today);
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            long[] totals = new long[3];
            expect(200, api.read(path)).body().forEach(day -> {
                totals[0] += day.path("credits").asLong();
                totals[1] += day.path("debits").asLong();
                totals[2] += day.path("entries").asLong();
            });
            assertThat(totals).containsExactly(credits, debits, entries);
        });
    }
}
