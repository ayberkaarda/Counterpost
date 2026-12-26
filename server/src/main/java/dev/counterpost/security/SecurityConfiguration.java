package dev.counterpost.security;

import dev.counterpost.web.Problems;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/** Every call needs a token from the identity provider with the scope for what it does (docs/adr/0009). */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    private static final String READ = "SCOPE_ledger:read";
    private static final String WRITE = "SCOPE_ledger:write";
    private static final String RECONCILE = "SCOPE_reconciliation:write";

    @Bean
    SecurityFilterChain api(HttpSecurity http, JsonMapper json) throws Exception {
        BearerTokenAuthenticationEntryPoint unauthenticated = new BearerTokenAuthenticationEntryPoint();
        BearerTokenAccessDeniedHandler denied = new BearerTokenAccessDeniedHandler();
        return http.authorizeHttpRequests(requests -> requests
                        // On a port of their own that is not published.
                        .requestMatchers(EndpointRequest.toAnyEndpoint())
                        .permitAll()
                        .requestMatchers("/openapi/**", "/docs", "/swagger-ui/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/v1/reconciliations")
                        .hasAuthority(RECONCILE)
                        .requestMatchers(HttpMethod.POST, "/v1/**")
                        .hasAuthority(WRITE)
                        .requestMatchers(HttpMethod.GET, "/v1/**")
                        .hasAuthority(READ)
                        .anyRequest()
                        .denyAll())
                .oauth2ResourceServer(server -> server.jwt(jwt -> {})
                        .authenticationEntryPoint((request, response, error) -> {
                            unauthenticated.commence(request, response, error);
                            write(json, response, "unauthenticated", "A valid access token is required.");
                        })
                        .accessDeniedHandler((request, response, error) -> {
                            denied.handle(request, response, error);
                            write(json, response, "forbidden", "The access token does not allow this.");
                        }))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // No cookies are used, so there is nothing that a foreign site could abuse.
                .csrf(AbstractHttpConfigurer::disable)
                .build();
    }

    /** An access token must end some day. The default validators accept one that has no expiry. */
    @Bean
    OAuth2TokenValidator<Jwt> expires() {
        return new JwtClaimValidator<Object>(JwtClaimNames.EXP, Objects::nonNull);
    }

    /** Idempotency keys belong to the subject, so nobody may come without one. */
    @Bean
    OAuth2TokenValidator<Jwt> hasSubject() {
        return new JwtClaimValidator<String>(JwtClaimNames.SUB, subject -> subject != null && !subject.isBlank());
    }

    private static void write(JsonMapper json, HttpServletResponse response, String code, String detail)
            throws IOException {
        HttpStatus status = HttpStatus.valueOf(response.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), Problems.problem(status, code, status.getReasonPhrase(), detail));
    }
}
