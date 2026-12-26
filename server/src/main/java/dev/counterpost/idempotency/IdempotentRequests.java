package dev.counterpost.idempotency;

import dev.counterpost.domain.Rejection;
import dev.counterpost.web.ApiException;
import dev.counterpost.web.Hashes;
import dev.counterpost.web.Problems;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs a mutating request once and answers every repetition with the stored response (docs/adr/0004).
 *
 * <p>The key, the effect of the request and the response are committed together or not at all.
 */
@Component
public class IdempotentRequests {

    public static final String REPLAYED = "Idempotency-Replayed";

    private record Reply(int status, String location, String body, boolean replayed) {}

    private final IdempotencyStore store;
    private final ConflictRetry retry;
    private final JsonMapper json;
    private final TransactionTemplate transaction;
    private final TransactionTemplate savepoint;
    private final Counter replays;

    IdempotentRequests(
            IdempotencyStore store,
            ConflictRetry retry,
            JsonMapper json,
            PlatformTransactionManager transactions,
            MeterRegistry metrics) {
        this.replays = Counter.builder("counterpost.idempotency.replays")
                .description("Requests that were answered with a stored response")
                .register(metrics);
        this.store = store;
        this.retry = retry;
        this.json = json;
        this.transaction = new TransactionTemplate(transactions);
        this.savepoint = new TransactionTemplate(transactions);
        this.savepoint.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    /**
     * Runs {@code operation} unless this key was used before.
     *
     * @param body the parsed request; formatting differences in the JSON do not make it another request
     * @param location the path of the created resource
     */
    public <T> ResponseEntity<T> create(
            HttpServletRequest request, String key, Object body, Supplier<T> operation, Function<T, String> location) {
        IdempotencyKey id = IdempotencyKey.of(request, key);
        String hash = Hashes.sha256(id.operation() + "\n" + json.writeValueAsString(body));
        Reply reply = retry.run(() -> transaction.execute(status -> run(id, hash, operation, location)));
        if (reply.replayed()) {
            replays.increment();
        }
        return respond(reply);
    }

    private <T> Reply run(IdempotencyKey key, String hash, Supplier<T> operation, Function<T, String> location) {
        if (!store.claim(key, hash)) {
            return replay(key, hash);
        }
        Reply reply;
        try {
            T result = savepoint.execute(status -> operation.get());
            reply = new Reply(201, location.apply(result), json.writeValueAsString(result), false);
        } catch (Rejection e) {
            reply = refusal(Problems.of(e));
        } catch (ApiException e) {
            reply = refusal(Problems.of(e));
        }
        store.complete(key, reply.status(), reply.location(), reply.body());
        return reply;
    }

    private Reply replay(IdempotencyKey key, String hash) {
        IdempotencyStore.Saved saved = store.receiveAgain(key)
                .orElseThrow(() -> new ConcurrencyFailureException("The idempotency record expired just now"));
        if (!hash.equals(saved.requestHash())) {
            throw new Rejection(
                    Rejection.Code.IDEMPOTENCY_KEY_REUSED,
                    "This key was already used for a different request (%s).".formatted(saved.operation()));
        }
        return new Reply(saved.status(), saved.location(), saved.body(), true);
    }

    private Reply refusal(ProblemDetail problem) {
        return new Reply(problem.getStatus(), null, json.writeValueAsString(problem), false);
    }

    /**
     * The first response and its repetitions are both written from the stored text, so they are equal to the last byte.
     * The type parameter only describes the success body for the generated API documentation.
     */
    @SuppressWarnings("unchecked")
    private static <T> ResponseEntity<T> respond(Reply reply) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(reply.status())
                .contentType(reply.status() < 400 ? MediaType.APPLICATION_JSON : MediaType.APPLICATION_PROBLEM_JSON);
        if (reply.location() != null) {
            response.header(HttpHeaders.LOCATION, URI.create(reply.location()).toString());
        }
        if (reply.replayed()) {
            response.header(REPLAYED, "true");
        }
        return (ResponseEntity<T>) response.body(reply.body());
    }
}
