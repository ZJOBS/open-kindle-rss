package com.openkindlerss.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.openkindlerss.identity.adapter.web.AuthController;
import com.openkindlerss.support.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 阶段 7.9 脱敏运维诊断摘要 API 集成测试。
 *
 * <p>验证诊断端点受会话保护、只读返回应用/数据库/迁移/健康/运维状态摘要且不泄露邮箱、
 * 连接串、存储路径或异常信息。
 */
@SpringBootTest
@AutoConfigureMockMvc
class OperationsDiagnosticsIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetBackupStatusFile() throws Exception {
        // 同 JVM 的其他集成测试可能写入共享备份状态文件，保证本测试的缺失降级断言独立。
        Files.deleteIfExists(backupStatusPath());
    }

    @Test
    void diagnosticsRequiresSessionAndSummarizesVersionsHealthAndStatusWithoutSensitiveData()
        throws Exception {
        mockMvc.perform(get("/api/v1/operations/diagnostics"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        UserSession alice = createUserWithSession("diagnostics-alice");

        MvcResult result = mockMvc.perform(get("/api/v1/operations/diagnostics")
                .cookie(alice.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.observedAt").isNotEmpty())
            .andExpect(jsonPath("$.application.name").value("open-kindle-rss"))
            .andExpect(jsonPath("$.application.version").value("0.1.0-SNAPSHOT"))
            .andExpect(jsonPath("$.application.javaVersion").isNotEmpty())
            .andExpect(jsonPath("$.database.available").value(true))
            .andExpect(jsonPath("$.database.productName").value("PostgreSQL"))
            .andExpect(jsonPath("$.database.productVersion").isNotEmpty())
            .andExpect(jsonPath("$.migrations.available").value(true))
            .andExpect(jsonPath("$.migrations.currentVersion").value("11"))
            .andExpect(jsonPath("$.migrations.appliedCount").value(11))
            .andExpect(jsonPath("$.migrations.pendingCount").value(0))
            .andExpect(jsonPath("$.migrations.upToDate").value(true))
            .andExpect(jsonPath("$.health.livenessStatus").value("UP"))
            .andExpect(jsonPath("$.health.readinessStatus").value("UP"))
            .andExpect(jsonPath("$.status.observedAt").isNotEmpty())
            .andExpect(jsonPath("$.status.scheduler.running").value(true))
            .andExpect(jsonPath("$.status.mail.configured").value(false))
            .andExpect(jsonPath("$.status.backup.available").value(false))
            .andExpect(jsonPath("$.status.backup.overdue").value(true))
            .andReturn();

        String responseText = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(responseText)
            .doesNotContain(alice.email())
            .doesNotContain(jdbcUrl())
            .doesNotContain("jdbc:")
            .doesNotContain("password")
            .doesNotContain("secret")
            .doesNotContain(artifactDirectory().toString())
            .doesNotContain(backupStatusPath().toString())
            .doesNotContain("last-backup-at");
    }

    private UserSession createUserWithSession(String prefix) throws Exception {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.app_user (id, email_normalized, status, created_at, updated_at) "
                + "VALUES (?, ?, 'ACTIVE', now(), now())",
            userId,
            email);
        String rawToken = "session-" + UUID.randomUUID();
        jdbcTemplate.update(
            "INSERT INTO app.user_session "
                + "(id, user_id, session_hash, created_at, expires_at, last_seen_at, revoked_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, NULL)",
            UUID.randomUUID(),
            userId,
            sha256(rawToken),
            Timestamp.from(Instant.now()),
            Timestamp.from(Instant.now().plusSeconds(86_400)),
            Timestamp.from(Instant.now()));
        return new UserSession(email, new Cookie(AuthController.SESSION_COOKIE_NAME, rawToken));
    }

    private static byte[] sha256(String value) throws Exception {
        return MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(StandardCharsets.UTF_8));
    }

    private record UserSession(String email, Cookie cookie) {
    }
}
