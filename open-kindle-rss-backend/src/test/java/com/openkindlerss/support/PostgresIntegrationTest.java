package com.openkindlerss.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Starts one embedded PostgreSQL 17 process per test JVM and points Spring at it.
 * This keeps integration tests runnable without Docker while still exercising real PostgreSQL.
 */
public abstract class PostgresIntegrationTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final String JDBC_URL = POSTGRES.getJdbcUrl("postgres", "postgres");

    protected static String jdbcUrl() {
        return JDBC_URL;
    }

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> JDBC_URL);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
    }

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().setRegisterShutdownHook(true).start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
