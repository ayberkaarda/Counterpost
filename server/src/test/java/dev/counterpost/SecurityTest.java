package dev.counterpost;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class SecurityTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Api api;

    @Test
    void refusesRequestsWithoutAValidToken() throws Exception {
        Instant later = Instant.now().plusSeconds(60);
        String scope = Tokens.FULL_SCOPE;
        for (String token : new String[] {
            null,
            "nonsense",
            Tokens.sign(Tokens.newKey(), Tokens.ISSUER, Tokens.AUDIENCE, "x", scope, later),
            Tokens.sign(Tokens.key(), "https://other.test", Tokens.AUDIENCE, "x", scope, later),
            Tokens.sign(Tokens.key(), Tokens.ISSUER, "another-api", "x", scope, later),
            Tokens.sign(
                    Tokens.key(),
                    Tokens.ISSUER,
                    Tokens.AUDIENCE,
                    "x",
                    scope,
                    Instant.now().minusSeconds(3600)),
            Tokens.sign(Tokens.key(), Tokens.ISSUER, Tokens.AUDIENCE, "x", scope, null),
            Tokens.sign(Tokens.key(), Tokens.ISSUER, Tokens.AUDIENCE, null, scope, later),
            Tokens.sign(Tokens.key(), Tokens.ISSUER, Tokens.AUDIENCE, " ", scope, later),
        }) {
            MockHttpServletResponse response = perform(get("/v1/accounts"), token);
            assertThat(response.getStatus()).as("%s", token).isEqualTo(401);
            assertThat(response.getHeader("WWW-Authenticate")).startsWith("Bearer");
            assertThat(response.getContentType()).startsWith("application/problem+json");
            assertThat(response.getContentAsString()).contains("\"unauthenticated\"");
        }
    }

    @Test
    void eachScopeAllowsOnlyItsOwnWork() throws Exception {
        String reader = Tokens.of("reader", "ledger:read");
        String writer = Tokens.of("writer", "ledger:write");
        String reconciler = Tokens.of("reconciler", "reconciliation:write");
        assertThat(status(get("/v1/accounts"), reader)).isEqualTo(200);
        assertThat(status(get("/v1/accounts"), writer)).isEqualTo(403);
        assertThat(status(deposit("NOBODY"), writer)).isEqualTo(404);
        assertThat(status(deposit("NOBODY"), reader)).isEqualTo(403);
        assertThat(status(deposit("NOBODY"), reconciler)).isEqualTo(403);
        assertThat(status(upload(), reconciler)).isEqualTo(201);
        assertThat(status(upload(), writer)).isEqualTo(403);
        assertThat(perform(deposit("NOBODY"), reader).getContentAsString()).contains("\"forbidden\"");
    }

    @Test
    void theSameKeyOfTwoClientsIsTwoRequests() throws Exception {
        String account = api.account("EUR", 0);
        String key = UUID.randomUUID().toString();
        for (String client : new String[] {"one", "two", "one"}) {
            String body = "{\"accountId\":\"" + account + "\",\"amount\":5,\"currency\":\"EUR\"}";
            assertThat(status(
                            post("/v1/deposits")
                                    .header("Idempotency-Key", key)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body),
                            Tokens.of(client, "ledger:write")))
                    .isEqualTo(201);
        }
        assertThat(api.available(account)).isEqualTo(10);
    }

    @Test
    void theDocumentationIsPublicAndUnknownPathsAreNot() throws Exception {
        assertThat(status(get("/openapi"), null)).isEqualTo(200);
        assertThat(status(get("/actuator/env"), null)).isEqualTo(401);
        assertThat(status(get("/secret"), Tokens.full())).isEqualTo(403);
    }

    private int status(MockHttpServletRequestBuilder request, String token) throws Exception {
        return perform(request, token).getStatus();
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static MockHttpServletRequestBuilder deposit(String account) {
        return post("/v1/deposits")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"accountId\":\"" + account + "\",\"amount\":5,\"currency\":\"EUR\"}");
    }

    private static MockHttpServletRequestBuilder upload() {
        return post("/v1/reconciliations?date=2020-01-01")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("text/csv")
                .content("line_id,transaction_id,amount,currency\n");
    }
}
