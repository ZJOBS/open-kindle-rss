package com.openkindlerss.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 每个测试 JVM 启动一个嵌入式 PostgreSQL 17 进程，并让 Spring 连接到该实例。
 * 这样无需 Docker 即可运行集成测试，同时仍然验证真实的 PostgreSQL 行为。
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
        // 测试默认关闭自动轮询与自动正文抓取，避免后台 Quartz 触发影响断言；路由/手动操作仍可测试。
        registry.add("polling.enabled", () -> "false");
        registry.add("content.fetch.enabled", () -> "false");
    }

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().setRegisterShutdownHook(true).start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
