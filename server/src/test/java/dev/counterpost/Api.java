package dev.counterpost;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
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

        public long number(String field) {
            return body.required(field).asLong();
        }
    }

    public Response send(String path, Object body) {
        String content = body instanceof String text ? text : json.writeValueAsString(body);
        return response(
                mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(content)));
    }

    public Response read(String path, Object... variables) {
        return response(mvc.perform(get(path, variables)));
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

    public static Response expect(int status, Response response) {
        if (response.status() != status) {
            throw new AssertionError(
                    "Expected %d but got %d: %s".formatted(status, response.status(), response.body()));
        }
        return response;
    }
}
