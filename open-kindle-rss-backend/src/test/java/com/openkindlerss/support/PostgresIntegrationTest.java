package com.openkindlerss.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 每个测试 JVM 启动一个嵌入式 PostgreSQL 17 进程，并让 Spring 连接到该实例。
 * 这样无需 Docker 即可运行集成测试，同时仍然验证真实的 PostgreSQL 行为。
 *
 * <p>EPUB artifact 目录同样指向每个测试 JVM 的临时目录，避免集成测试在仓库工作区写入生成文件。
 */
public abstract class PostgresIntegrationTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final String JDBC_URL = POSTGRES.getJdbcUrl("postgres", "postgres");
    private static final Path ARTIFACT_DIRECTORY = createArtifactDirectory();
    private static final Path INSTANCE_MARKER = createInstanceMarkerPath();
    private static final Path BACKUP_STATUS = createRuntimeDirectory().resolve("last-backup-at");

    protected static String jdbcUrl() {
        return JDBC_URL;
    }

    protected static Path artifactDirectory() {
        return ARTIFACT_DIRECTORY;
    }

    protected static Path instanceMarkerPath() {
        return INSTANCE_MARKER;
    }

    protected static Path backupStatusPath() {
        return BACKUP_STATUS;
    }

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> JDBC_URL);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("delivery.artifact-directory", () -> ARTIFACT_DIRECTORY.toString());
        registry.add("delivery.safety.instance-marker-file", () -> INSTANCE_MARKER.toString());
        registry.add("operations.backup.status-file", () -> BACKUP_STATUS.toString());
        // 测试默认关闭自动轮询与自动正文抓取，避免后台 Quartz 触发影响断言；路由/手动操作仍可测试。
        registry.add("polling.enabled", () -> "false");
        registry.add("content.fetch.enabled", () -> "false");
        registry.add("operations.recovery.enabled", () -> "false");
        registry.add("operations.cleanup.enabled", () -> "false");
        // delivery.automation.* 默认值在 application.yaml 中即为 false；不在此覆盖，
        // 以便启用自动投递的子类测试可以通过 @DynamicPropertySource 显式开启。
    }

    private static Path createArtifactDirectory() {
        try {
            return Files.createTempDirectory("open-kindle-rss-test-epubs-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static Path createInstanceMarkerPath() {
        return createRuntimeDirectory().resolve("instance-token");
    }

    private static Path createRuntimeDirectory() {
        try {
            return Files.createTempDirectory("open-kindle-rss-test-runtime-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().setRegisterShutdownHook(true).start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
