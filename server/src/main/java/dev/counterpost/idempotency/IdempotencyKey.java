package dev.counterpost.idempotency;

import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.Objects;

/**
 * Who sent the request, under which key, and to which operation. The client is the subject of the access
 * token, so keys of different clients never collide.
 */
public record IdempotencyKey(String client, String key, String operation) {

    public static final String HEADER = "Idempotency-Key";

    /** 1 to 100 visible ASCII characters. */
    public static final String FORMAT = "[\\x21-\\x7E]{1,100}";

    static IdempotencyKey of(HttpServletRequest request, String key) {
        Principal principal = Objects.requireNonNull(request.getUserPrincipal(), "The request is not authenticated");
        return new IdempotencyKey(principal.getName(), key, request.getMethod() + " " + request.getRequestURI());
    }
}
