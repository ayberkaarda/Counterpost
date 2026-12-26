package dev.counterpost.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.counterpost.web.SqlStates;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.PessimisticLockingFailureException;

class ConflictRetryTest {

    private final ConflictRetry retry = new ConflictRetry(new SimpleMeterRegistry());
    private final AtomicInteger calls = new AtomicInteger();

    @ParameterizedTest
    @ValueSource(strings = {SqlStates.DEADLOCK, SqlStates.SERIALIZATION_FAILURE})
    void repeatsATransactionThatLostAConflict(String state) {
        assertThat(retry.run(() -> {
                    if (calls.incrementAndGet() < 3) {
                        throw failure(state);
                    }
                    return "done";
                }))
                .isEqualTo("done");
        assertThat(calls).hasValue(3);
    }

    @Test
    void givesUpAfterTheLastAttempt() {
        assertThatThrownBy(() -> retry.run(() -> {
                    calls.incrementAndGet();
                    throw failure(SqlStates.DEADLOCK);
                }))
                .isInstanceOf(PessimisticLockingFailureException.class);
        assertThat(calls).hasValue(ConflictRetry.ATTEMPTS);
    }

    @Test
    void doesNotRepeatALockTimeout() {
        assertThatThrownBy(() -> retry.run(() -> {
                    calls.incrementAndGet();
                    throw failure(SqlStates.LOCK_TIMEOUT);
                }))
                .isInstanceOf(PessimisticLockingFailureException.class);
        assertThat(calls).hasValue(1);
    }

    private static PessimisticLockingFailureException failure(String state) {
        return new PessimisticLockingFailureException("test", new SQLException("test", state));
    }
}
