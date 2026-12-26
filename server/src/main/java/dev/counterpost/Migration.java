package dev.counterpost;

import java.util.Map;
import org.flywaydb.core.Flyway;

/**
 * Brings the schema up to date as its owner. Runs as a process of its own, so that the service never holds the password
 * of a role that could switch off the rules of the ledger.
 */
final class Migration {

    private Migration() {}

    static void run(Map<String, String> environment) {
        Flyway.configure()
                .dataSource(
                        environment.get("COUNTERPOST_DB_URL"),
                        environment.get("COUNTERPOST_DB_OWNER"),
                        environment.get("COUNTERPOST_DB_OWNER_PASSWORD"))
                .placeholders(Map.of("app_role", "counterpost_app"))
                .load()
                .migrate();
    }
}
