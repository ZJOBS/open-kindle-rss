package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.delivery.application.DeliverySafetyService;
import com.openkindlerss.delivery.application.DeliverySafetyService.InstanceMarkerOutcome;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 独立嵌入式 PostgreSQL 实例验证实例运行标记初始化与疑似备份恢复检测。
 *
 * <p>使用独立数据库与本地临时标记文件，避免影响共享测试上下文。首次启动初始化数据库侧随机
 * 令牌并写出本地标记文件；本地标记缺失或与数据库不一致时保守暂停自动投递、轮换令牌并记录
 * 事件快照；日志不输出令牌内容。
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class DeliverySafetyStartupIntegrationTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final Path ARTIFACT_DIRECTORY = createArtifactDirectory();
    private static final Path MARKER_FILE = createMarkerFile();

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().setRegisterShutdownHook(true).start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static Path createArtifactDirectory() {
        try {
            return Files.createTempDirectory("open-kindle-rss-safety-startup-epubs-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static Path createMarkerFile() {
        try {
            return Files.createTempDirectory("open-kindle-rss-safety-startup-runtime-")
                .resolve("runtime")
                .resolve("instance-token");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("delivery.artifact-directory", () -> ARTIFACT_DIRECTORY.toString());
        registry.add("delivery.safety.instance-marker-file", () -> MARKER_FILE.toString());
        registry.add("polling.enabled", () -> "false");
        registry.add("content.fetch.enabled", () -> "false");
        registry.add("operations.recovery.enabled", () -> "false");
        registry.add("spring.quartz.auto-startup", () -> "false");
    }

    @Autowired
    private DeliverySafetyService safetyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void startupInitializesMarkerAndSuspectedRestorePausesAutomation(CapturedOutput output)
        throws Exception {
        UUID initialToken = jdbcTemplate.queryForObject(
            "SELECT instance_token FROM app.runtime_instance_state WHERE id = 1", UUID.class);
        assertThat(initialToken).isNotNull();
        assertThat(Files.readString(MARKER_FILE, StandardCharsets.UTF_8).trim())
            .isEqualTo(initialToken.toString());
        assertThat(state()).containsEntry("auto_delivery_paused", true)
            .containsEntry("pause_reason", "INITIAL_SAFE_DEFAULT");

        // 标记一致时重复核对不判定恢复、不轮换令牌。
        assertThat(safetyService.verifyInstanceMarker()).isEqualTo(InstanceMarkerOutcome.MATCHED);
        assertThat(currentToken()).isEqualTo(initialToken);
        assertThat(state().get("pause_reason")).isEqualTo("INITIAL_SAFE_DEFAULT");
        assertThat(eventCount("BACKUP_RESTORE_DETECTED")).isZero();

        UUID userId = createUser("safety-startup");
        insertBatch(userId, "UNCERTAIN", null, null, "SMTP_RESULT_UNKNOWN");
        insertBatch(userId, "SENDING", "active-send-worker", Instant.now().plusSeconds(3600), null);

        // 本地标记文件缺失（例如恢复到新卷）视为疑似备份恢复并轮换令牌。
        Files.delete(MARKER_FILE);
        assertThat(safetyService.verifyInstanceMarker())
            .isEqualTo(InstanceMarkerOutcome.RESTORE_SUSPECTED);
        UUID rotatedOnce = currentToken();
        assertThat(rotatedOnce).isNotEqualTo(initialToken);
        assertThat(Files.readString(MARKER_FILE, StandardCharsets.UTF_8).trim())
            .isEqualTo(rotatedOnce.toString());
        assertThat(state()).containsEntry("auto_delivery_paused", true)
            .containsEntry("pause_reason", "BACKUP_RESTORE_SUSPECTED");
        Map<String, Object> firstRestoreEvent = latestRestoreEvent();
        assertThat(firstRestoreEvent.get("actor_user_id")).isNull();
        assertThat(firstRestoreEvent.get("pause_reason")).isEqualTo("BACKUP_RESTORE_SUSPECTED");
        assertThat(firstRestoreEvent.get("uncertain_batch_count")).isEqualTo(1);
        assertThat(firstRestoreEvent.get("sending_batch_count")).isEqualTo(1);

        // 本地标记与数据库令牌不一致（例如仅恢复数据库备份）同样判定为疑似恢复。
        UUID foreignToken = UUID.randomUUID();
        Files.writeString(MARKER_FILE, foreignToken.toString(), StandardCharsets.UTF_8);
        assertThat(safetyService.verifyInstanceMarker())
            .isEqualTo(InstanceMarkerOutcome.RESTORE_SUSPECTED);
        UUID rotatedTwice = currentToken();
        assertThat(rotatedTwice).isNotEqualTo(rotatedOnce);
        assertThat(Files.readString(MARKER_FILE, StandardCharsets.UTF_8).trim())
            .isEqualTo(rotatedTwice.toString());
        assertThat(eventCount("BACKUP_RESTORE_DETECTED")).isEqualTo(2);

        // 日志只记录是否可读/结果，不输出数据库或文件令牌内容。
        assertThat(output.getOut())
            .contains("Delivery safety backup restore suspected")
            .doesNotContain(initialToken.toString())
            .doesNotContain(rotatedOnce.toString())
            .doesNotContain(rotatedTwice.toString())
            .doesNotContain(foreignToken.toString());
    }

    private Map<String, Object> state() {
        return jdbcTemplate.queryForMap(
            "SELECT auto_delivery_paused, pause_reason, paused_at, updated_at "
                + "FROM app.delivery_safety_state WHERE id = 1");
    }

    private UUID currentToken() {
        return jdbcTemplate.queryForObject(
            "SELECT instance_token FROM app.runtime_instance_state WHERE id = 1", UUID.class);
    }

    private int eventCount(String eventType) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.delivery_safety_event WHERE event_type = ?",
            Integer.class,
            eventType);
        return count == null ? 0 : count;
    }

    private Map<String, Object> latestRestoreEvent() {
        return jdbcTemplate.queryForMap(
            "SELECT actor_user_id, pause_reason, uncertain_batch_count, sending_batch_count "
                + "FROM app.delivery_safety_event WHERE event_type = 'BACKUP_RESTORE_DETECTED' "
                + "ORDER BY occurred_at DESC, id DESC LIMIT 1");
    }

    private UUID createUser(String prefix) {
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at) "
                + "VALUES (?, ?, 'ACTIVE', now(), now())",
            userId,
            prefix + "-" + userId + "@example.com");
        return userId;
    }

    private void insertBatch(
        UUID userId, String status, String leaseOwner, Instant leaseUntil, String errorCode) {
        Instant now = Instant.now();
        jdbcTemplate.update(
            "INSERT INTO app.delivery_batch ("
                + "id, user_id, trigger_type, trigger_request_id, window_start, window_end, "
                + "timezone, plan_version, status, created_at, last_error_code, lease_owner, "
                + "lease_until) VALUES (?, ?, 'MANUAL', ?, ?, ?, 'UTC', 1, ?, ?, ?, ?, ?)",
            UUID.randomUUID(),
            userId,
            UUID.randomUUID(),
            Timestamp.from(now.minusSeconds(3600)),
            Timestamp.from(now),
            status,
            Timestamp.from(now),
            errorCode,
            leaseOwner,
            leaseUntil == null ? null : Timestamp.from(leaseUntil));
    }
}
