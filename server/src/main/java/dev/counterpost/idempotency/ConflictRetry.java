package dev.counterpost.idempotency;

import dev.counterpost.web.SqlStates;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * Repeats a whole database transaction that PostgreSQL aborted because of another one. A lock timeout is not repeated:
 * the client has already waited, and more attempts would only add load.
 */
@Component
class ConflictRetry {

    static final int ATTEMPTS = 4;

    private static final Logger log = LoggerFactory.getLogger(ConflictRetry.class);

    <T> T run(Supplier<T> transaction) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transaction.get();
            } catch (DataAccessException e) {
                if (attempt == ATTEMPTS || !isConflict(e)) {
                    throw e;
                }
                log.info("Transaction conflict, attempt {} of {}: {}", attempt, ATTEMPTS, e.getMessage());
                // A random pause, longer each time, so that the same transactions do not meet again.
                LockSupport.parkNanos(
                        ThreadLocalRandom.current().nextLong(TimeUnit.MILLISECONDS.toNanos(10L << attempt)));
            }
        }
    }

    private static boolean isConflict(DataAccessException e) {
        String state = SqlStates.of(e);
        return state == null
                ? e instanceof ConcurrencyFailureException
                : state.equals(SqlStates.SERIALIZATION_FAILURE) || state.equals(SqlStates.DEADLOCK);
    }
}
