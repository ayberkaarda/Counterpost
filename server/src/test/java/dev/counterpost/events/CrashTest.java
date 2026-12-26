package dev.counterpost.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.counterpost.LedgerInvariants;
import dev.counterpost.TestDatabase;
import dev.counterpost.Tokens;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the packaged service as a process of its own and kills it without warning (SIGKILL, or its counterpart on
 * Windows). Nothing in the service knows about these tests.
 */
class CrashTest {

    private static final int ACCOUNTS = 8;

    private final String topic = "crash-" + UUID.randomUUID();
    private final HttpClient http = HttpClient.newHttpClient();
    private PostgreSQLContainer postgres;
    private JdbcClient jdbc;
    private Process service;
    private int port;

    @BeforeEach
    void ownDatabase() {
        postgres = TestDatabase.start();
        jdbc = JdbcClient.create(TestDatabase.asService(postgres));
    }

    @AfterEach
    void stop() throws InterruptedException {
        kill();
        postgres.stop();
    }

    /** The test itself holds the lock of the publisher, so the kill falls between commit and publish with certainty. */
    @Test
    void aKillBetweenCommitAndPublishLosesNoEvent() throws Exception {
        commitWithoutPublishing();
        assertThat(waiting()).isEqualTo(2 * ACCOUNTS);

        start();
        assertEverythingArrives();
    }

    /** A lock on one event keeps the publisher from marking its batch, so the kill falls after Kafka has the events. */
    @Test
    void aKillBetweenPublishAndMarkRepeatsEventsWithoutApplyingThemTwice() throws Exception {
        commitWithoutPublishing();
        try (var connection = TestDatabase.asService(postgres).getConnection();
                var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("select 1 from outbox_event order by seq desc limit 1 for update");
            start();
            await().atMost(Duration.ofSeconds(60))
                    .ignoreExceptions()
                    .until(() -> Broker.readAll(topic).size() >= 2 * ACCOUNTS);
            kill();
            connection.rollback();
        }
        assertThat(waiting()).isEqualTo(2 * ACCOUNTS);

        start();
        assertEverythingArrives();
        assertThat(Broker.readAll(topic)).as("each event at least twice").hasSizeGreaterThanOrEqualTo(4 * ACCOUNTS);
    }

    /** The address cannot even be resolved, as when the broker's container does not exist yet. */
    @Test
    void theServiceStartsAndMovesMoneyWithoutKafka() throws Exception {
        start("--spring.kafka.bootstrap-servers=no-such-broker.invalid:9092");
        openAccounts();
        assertThat(waiting()).isEqualTo(2 * ACCOUNTS);
        kill();
        start();
        assertEverythingArrives();
    }

    /** Kills at arbitrary moments. */
    @Test
    void repeatedKillsUnderLoadLoseNothingAndMoveNothingTwice() throws Exception {
        start();
        openAccounts();
        Map<String, String> unanswered = new ConcurrentHashMap<>();
        AtomicInteger sent = new AtomicInteger();
        for (int round = 0; round < 3; round++) {
            AtomicInteger answered = new AtomicInteger();
            try (var clients = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int client = 0; client < 8; client++) {
                    clients.execute(() -> transferUntilTheServiceDies(unanswered, sent, answered));
                }
                await().atMost(Duration.ofSeconds(60)).until(() -> answered.get() >= 200);
                kill();
            }
            start();
            // What a client does when it got no answer: the same request with the same key.
            for (Map.Entry<String, String> request : unanswered.entrySet()) {
                assertThat(post("/v1/transfers", request.getKey(), request.getValue()))
                        .isEqualTo(201);
            }
            unanswered.clear();
        }
        assertThat(count("select count(*) from ledger_transaction where kind = 'TRANSFER'"))
                .isEqualTo(sent.get());
        assertEverythingArrives();
    }

    private void commitWithoutPublishing() throws Exception {
        try (var publisher = TestDatabase.asService(postgres).getConnection();
                var statement = publisher.createStatement()) {
            statement.execute("select pg_advisory_lock(hashtext('counterpost.outbox'))");
            start();
            openAccounts();
            kill();
        }
    }

    private void transferUntilTheServiceDies(
            Map<String, String> unanswered, AtomicInteger sent, AtomicInteger answered) {
        while (true) {
            int n = sent.getAndIncrement();
            String key = "crash-" + n;
            String body = """
                    {"fromAccountId":"CRASH-%d","toAccountId":"CRASH-%d","amount":1,"currency":"EUR"}
                    """.formatted(n % ACCOUNTS, (n + 1 + n / ACCOUNTS % (ACCOUNTS - 1)) % ACCOUNTS);
            unanswered.put(key, body);
            try {
                if (post("/v1/transfers", key, body) != 201) {
                    return;
                }
            } catch (IOException e) {
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            unanswered.remove(key);
            answered.incrementAndGet();
        }
    }

    private void assertEverythingArrives() {
        await().atMost(Duration.ofSeconds(60)).until(() -> waiting() == 0);

        Map<String, Long> seqById = new HashMap<>();
        jdbc.sql("select id, seq from outbox_event").query(rs -> {
            seqById.put(rs.getString("id"), rs.getLong("seq"));
        });
        // A kill in the middle of a batch leaves a Kafka transaction open. Records behind it are written but stay
        // invisible until the broker gives that transaction up.
        await().atMost(Duration.ofSeconds(60))
                .untilAsserted(() -> assertThat(Broker.readAll(topic).stream()
                                .map(CrashTest::eventId)
                                .distinct()
                                .count())
                        .as("events in Kafka")
                        .isEqualTo(seqById.size()));
        Set<String> seen = new LinkedHashSet<>();
        Map<String, Long> lastSeqByKey = new HashMap<>();
        List<String> outOfOrder = new ArrayList<>();
        Broker.readAll(topic).forEach(record -> {
            String id = eventId(record);
            // A repeated event is allowed. A new one must come after all earlier ones with its key.
            if (seen.add(id)) {
                long seq = seqById.get(id);
                Long previous = lastSeqByKey.put(record.key(), seq);
                if (previous != null && previous > seq) {
                    outOfOrder.add(id);
                }
            }
        });
        assertThat(seen).as("events in Kafka").containsExactlyInAnyOrderElementsOf(seqById.keySet());
        assertThat(outOfOrder).as("events out of order").isEmpty();

        LedgerInvariants.check(jdbc);
        await().atMost(Duration.ofSeconds(60))
                .untilAsserted(() -> assertThat(count("""
                        select count(*) from
                          (select account_id, sum(credits) - sum(debits) as total, sum(entries) as entries
                             from daily_activity group by account_id) d
                          full join (select id, posted, entry_count from account where type = 'CUSTOMER') a
                               on a.id = d.account_id
                         where a.posted is distinct from d.total or a.entry_count is distinct from d.entries
                        """))
                        .as("accounts whose read model differs")
                        .isZero());
    }

    private static String eventId(ConsumerRecord<String, String> record) {
        return new String(record.headers().lastHeader("event-id").value(), StandardCharsets.UTF_8);
    }

    private void openAccounts() throws IOException, InterruptedException {
        for (int i = 0; i < ACCOUNTS; i++) {
            assertThat(post("/v1/accounts", "open-" + i, """
                            {"id":"CRASH-%d","currency":"EUR","name":"Crash test"}""".formatted(i))).isEqualTo(201);
            assertThat(post("/v1/deposits", "deposit-" + i, """
                            {"accountId":"CRASH-%d","amount":1000000,"currency":"EUR"}""".formatted(i))).isEqualTo(201);
        }
    }

    private int post(String path, String key, String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + Tokens.full())
                .header("Idempotency-Key", key)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private void start(String... arguments) throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx384m",
                "-jar",
                System.getProperty("counterpost.jar"),
                "--server.address=127.0.0.1",
                "--server.port=" + port,
                "--management.server.port=" + port,
                "--counterpost.events.topic=" + topic));
        command.addAll(List.of(arguments));
        Path log = Files.createDirectories(Path.of("build", "crash-test")).resolve(port + ".log");
        ProcessBuilder builder =
                new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("COUNTERPOST_DB_URL", postgres.getJdbcUrl());
        builder.environment().put("COUNTERPOST_DB_USER", "counterpost_app");
        builder.environment().put("COUNTERPOST_DB_PASSWORD", "app");
        builder.environment().put("COUNTERPOST_AUTH_ISSUER", Tokens.ISSUER);
        builder.environment().put("COUNTERPOST_AUTH_KEYS", Tokens.keysUrl());
        builder.environment().put("COUNTERPOST_KAFKA", Broker.address());
        service = builder.start();
        await().atMost(Duration.ofSeconds(60)).ignoreExceptions().until(() -> {
            HttpRequest health = HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + "/actuator/health/readiness"))
                    .build();
            return http.send(health, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        });
    }

    private void kill() throws InterruptedException {
        service.destroyForcibly().waitFor();
    }

    private long waiting() {
        return count("select count(*) from outbox_event where published_at is null");
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
