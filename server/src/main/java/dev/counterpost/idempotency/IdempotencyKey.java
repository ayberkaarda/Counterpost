package dev.counterpost.idempotency;

import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;

/** Who sent the request, under which key, and to which operation. Keys of different clients never collide. */
public record IdempotencyKey(String client, String key, String operation) {

    public static final String HEADER = "Idempotency-Key";

    /** 1 to 100 visible ASCII characters. */
    public static final String FORMAT = "[\\x21-\\x7E]{1,100}";

    static IdempotencyKey of(HttpServletRequest request, String key) {
        Principal principal = request.getUserPrincipal();
        return new IdempotencyKey(
                principal == null ? "anonymous" : principal.getName(),
                key,
                request.getMethod() + " " + request.getRequestURI());
    }
}
