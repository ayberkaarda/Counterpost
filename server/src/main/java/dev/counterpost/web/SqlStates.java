package dev.counterpost.web;

import java.sql.SQLException;

/** The PostgreSQL error codes that the service reacts to. */
public final class SqlStates {

    public static final String SERIALIZATION_FAILURE = "40001";
    public static final String DEADLOCK = "40P01";
    public static final String LOCK_TIMEOUT = "55P03";

    public static final String NUMERIC_OVERFLOW = "22003";
    private static final String CHECK_VIOLATION = "23514";

    private SqlStates() {}

    /** Whether the named constraint refused the statement. */
    public static boolean violates(Throwable error, String constraint) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getMessage() != null) {
                return CHECK_VIOLATION.equals(sql.getSQLState())
                        && sql.getMessage().contains('"' + constraint + '"');
            }
        }
        return false;
    }

    /** The SQL state behind an exception, or null if the database did not cause it. */
    public static String of(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                return sql.getSQLState();
            }
        }
        return null;
    }
}
