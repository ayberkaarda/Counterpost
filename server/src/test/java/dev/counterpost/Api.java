package dev.counterpost;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Calls the HTTP API the way a client does, and opens accounts that no other test uses. */
@TestComponent
public class Api {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private final MockMvcTester mvc;
    private final JsonMapper json;

    Api(MockMvc mvc, JsonMapper json) {
        this.mvc = MockMvcTester.create(mvc);
        this.json = json;
    }

    public record Response(int status, JsonNode body, MvcTestResult raw) {

        public String text(String field) {
            return body.path(field).asString("");
        }

        public boolean replayed() {
            return "true".equals(raw.getResponse().getHeader("Idempotency-Replayed"));
        }

        public long number(String field) {
            return body.required(field).asLong();
        }
    }

    /** Sends a new request under a key of its own. */
    public Response send(String path, Object body) {
        return send(UUID.randomUUID().toString(), path, body);
    }

    public Response send(String key, String path, Object body) {
        String content = body instanceof String text ? text : json.writeValueAsString(body);
        return response(mvc.perform(
                request(path, key).contentType(MediaType.APPLICATION_JSON).content(content)));
    }

    private static MockHttpServletRequestBuilder request(String path, String key) {
        MockHttpServletRequestBuilder request = post(path).header("Authorization", "Bearer " + Tokens.full());
        return key == null ? request : request.header("Idempotency-Key", key);
    }

    /** Uploads a settlement file. */
    public Response upload(String key, LocalDate date, String file) {
        return response(mvc.perform(request("/v1/reconciliations?date=" + date, key)
                .contentType("text/csv")
                .content(file)));
    }

    /** Repeats a request with the same key as long as the service is busy, as a client should. */
    public Response sendUntilAnswered(String path, Object body) {
        String key = UUID.randomUUID().toString();
        Response response = send(key, path, body);
        for (int attempt = 1; response.status() == 503 && attempt < 10; attempt++) {
            response = send(key, path, body);
        }
        return response;
    }

    public Response read(String path, Object... variables) {
        return response(mvc.perform(get(path, variables).header("Authorization", "Bearer " + Tokens.full())));
    }

    private Response response(MvcTestResult result) {
        if (result.getUnresolvedException() != null) {
            throw new AssertionError(result.getUnresolvedException());
        }
        byte[] body = result.getResponse().getContentAsByteArray();
        return new Response(
                result.getResponse().getStatus(), body.length == 0 ? json.nullNode() : json.readTree(body), result);
    }

    /** Opens a customer account and, if {@code balance} is not zero, deposits it. */
    public String account(String currency, long balance) {
        String id = "T-%06d".formatted(SEQUENCE.incrementAndGet());
        expect(201, send("/v1/accounts", Map.of("id", id, "currency", currency, "name", "Test " + id)));
        if (balance != 0) {
            expect(201, send("/v1/deposits", cash(id, balance, currency)));
        }
        return id;
    }

    public static Map<String, Object> cash(String account, long amount, String currency) {
        return Map.of("accountId", account, "amount", amount, "currency", currency);
    }

    public static Map<String, Object> transfer(String from, String to, long amount, String currency) {
        return Map.of("fromAccountId", from, "toAccountId", to, "amount", amount, "currency", currency);
    }

    public static Map<String, Object> payment(String payer, String payee, long amount, String currency) {
        return Map.of("payerAccountId", payer, "payeeAccountId", payee, "amount", amount, "currency", currency);
    }

    public long available(String account) {
        return expect(200, read("/v1/accounts/" + account)).number("available");
    }

    public static Response expect(int status, Response response) {
        if (response.status() != status) {
            throw new AssertionError(
                    "Expected %d but got %d: %s".formatted(status, response.status(), response.body()));
        }
        return response;
    }
}
