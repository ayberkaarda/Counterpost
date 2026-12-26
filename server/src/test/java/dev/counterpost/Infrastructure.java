package dev.counterpost;

import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/** Containers shared by all tests of the build. The roles come from the same script that production uses. */
@TestConfiguration(proxyBeanMethods = false)
public class Infrastructure {

    public static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:18.7-alpine");

    private static final PostgreSQLContainer POSTGRES = postgres();

    @SuppressWarnings("resource") // Stopped by Testcontainers when the JVM exits.
    private static PostgreSQLContainer postgres() {
        PostgreSQLContainer postgres = new PostgreSQLContainer(POSTGRES_IMAGE)
                .withDatabaseName("counterpost")
                .withUsername("postgres")
                .withPassword("superuser")
                .withEnv("COUNTERPOST_DB_OWNER_PASSWORD", "owner")
                .withEnv("COUNTERPOST_DB_APP_PASSWORD", "app")
                .withCopyFileToContainer(
                        MountableFile.forHostPath(Path.of("..", "scripts", "db", "init-roles.sh"), 0755),
                        "/docker-entrypoint-initdb.d/10-init-roles.sh");
        postgres.start();
        Migration.run(Map.of(
                "COUNTERPOST_DB_URL", postgres.getJdbcUrl(),
                "COUNTERPOST_DB_OWNER", "counterpost_owner",
                "COUNTERPOST_DB_OWNER_PASSWORD", "owner"));
        return postgres;
    }

    public static PostgreSQLContainer database() {
        return POSTGRES;
    }

    @Bean
    DynamicPropertyRegistrar databaseProperties() {
        return registry -> {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", () -> "counterpost_app");
            registry.add("spring.datasource.password", () -> "app");
        };
    }
}
