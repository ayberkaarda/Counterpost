package dev.counterpost;

import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** A migrated database for a test that must not share one. */
public final class TestDatabase {

    private TestDatabase() {}

    public static PostgreSQLContainer start() {
        return Infrastructure.postgres();
    }

    /** Connects as the restricted role of the service. */
    public static DataSource asService(PostgreSQLContainer postgres) {
        return new DriverManagerDataSource(postgres.getJdbcUrl(), "counterpost_app", "app");
    }
}
