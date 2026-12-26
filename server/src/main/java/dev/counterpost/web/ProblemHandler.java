package dev.counterpost.web;

import dev.counterpost.domain.Rejection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns every error into an RFC 9457 problem with a stable {@code code} that clients can switch on. */
@RestControllerAdvice
class ProblemHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemHandler.class);

    record Violation(String field, String message) {}

    @ExceptionHandler
    ProblemDetail rejected(Rejection e) {
        return problem(
                HttpStatus.UNPROCESSABLE_CONTENT, e.code().name().toLowerCase(Locale.ROOT), "Rejected", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> refused(ApiException e) {
        return ResponseEntity.status(e.status())
                .body(problem(e.status(), e.code(), e.status().getReasonPhrase(), e.getMessage()));
    }

    /** Too many writers on the same rows, or no free connection. The request changed nothing and can be repeated. */
    @ExceptionHandler({
        CannotAcquireLockException.class,
        QueryTimeoutException.class,
        CannotCreateTransactionException.class
    })
    ResponseEntity<ProblemDetail> busy(RuntimeException e) {
        log.warn("Request gave up waiting for the database: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(problem(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "busy",
                        "Busy",
                        "The accounts are busy. Nothing was changed, try again."));
    }

    @ExceptionHandler
    ProblemDetail unexpected(Exception e) {
        log.error("Unexpected error", e);
        return problem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "internal_error",
                "Internal error",
                "The request could not be completed.");
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return invalid(
                e.getBindingResult().getAllErrors().stream()
                        .map(error -> new Violation(
                                error instanceof FieldError field ? field.getField() : error.getObjectName(),
                                error.getDefaultMessage())),
                headers);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return invalid(
                e.getParameterValidationResults().stream()
                        .flatMap(result -> result.getResolvableErrors().stream()
                                .map(error -> new Violation(
                                        result.getMethodParameter().getParameterName(), error.getDefaultMessage()))),
                headers);
    }

    private static ResponseEntity<Object> invalid(Stream<Violation> violations, HttpHeaders headers) {
        List<Violation> sorted = violations
                .sorted(java.util.Comparator.comparing(Violation::field))
                .toList();
        ProblemDetail problem = problem(
                HttpStatus.BAD_REQUEST, "invalid_request", "Invalid request", "The request has invalid values.");
        problem.setProperty("violations", sorted);
        return new ResponseEntity<>(problem, headers, HttpStatus.BAD_REQUEST);
    }

    /** Problems that Spring creates itself, for example for a malformed body, get a code as well. */
    @Override
    protected ResponseEntity<Object> createResponseEntity(
            Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            Map<String, Object> properties = problem.getProperties();
            if (properties == null || !properties.containsKey("code")) {
                HttpStatus known = HttpStatus.resolve(status.value());
                problem.setProperty(
                        "code", known == null ? "error" : known.name().toLowerCase(Locale.ROOT));
            }
        }
        return new ResponseEntity<>(body, headers, status);
    }

    static ProblemDetail problem(HttpStatus status, String code, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setProperty("code", code);
        return problem;
    }
}
