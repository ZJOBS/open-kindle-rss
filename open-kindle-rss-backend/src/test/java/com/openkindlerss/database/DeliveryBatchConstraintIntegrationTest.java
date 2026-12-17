package com.openkindlerss.database;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.support.PostgresIntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class DeliveryBatchConstraintIntegrationTest extends PostgresIntegrationTest {

    private static final Instant WINDOW_START = Instant.parse("2026-12-16T23:00:00Z");
    private static final Instant WINDOW_END = Instant.parse("2026-12-17T23:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void scheduledBatchWindowIsUniquePerUserAndPlanVersion() {
        UUID userId = insertUser("scheduled@example.invalid");
        insertBatch(userId, "SCHEDULED", null, WINDOW_START, WINDOW_END, 1);

        assertThatThrownBy(() -> insertBatch(userId, "SCHEDULED", null, WINDOW_START, WINDOW_END, 1))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void manualBatchRequestIsIdempotentPerUser() {
        UUID userId = insertUser("manual@example.invalid");
        UUID requestId = UUID.randomUUID();
        insertBatch(userId, "MANUAL", requestId, WINDOW_START, WINDOW_END, 1);

        assertThatThrownBy(() -> insertBatch(userId, "MANUAL", requestId, WINDOW_START, WINDOW_END, 1))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void manualBatchRequiresTriggerRequestId() {
        UUID userId = insertUser("missing-request@example.invalid");

        assertThatThrownBy(() -> insertBatch(userId, "MANUAL", null, WINDOW_START, WINDOW_END, 1))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void batchWindowMustEndAfterItStarts() {
        UUID userId = insertUser("bad-window@example.invalid");

        assertThatThrownBy(() -> insertBatch(userId, "SCHEDULED", null, WINDOW_START, WINDOW_START, 1))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID insertUser(String email) {
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO app.app_user "
                        + "(id, email_normalized, status, created_at, updated_at) "
                        + "VALUES (?, ?, 'ACTIVE', ?, ?)",
                userId,
                email,
                Timestamp.from(WINDOW_START),
                Timestamp.from(WINDOW_START));
        return userId;
    }

    private void insertBatch(
            UUID userId,
            String triggerType,
            UUID triggerRequestId,
            Instant windowStart,
            Instant windowEnd,
            int planVersion) {
        jdbcTemplate.update(
                "INSERT INTO app.delivery_batch "
                        + "(id, user_id, trigger_type, trigger_request_id, window_start, window_end, "
                        + "timezone, plan_version, status, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 'UTC', ?, 'PLANNED', ?)",
                UUID.randomUUID(),
                userId,
                triggerType,
                triggerRequestId,
                Timestamp.from(windowStart),
                Timestamp.from(windowEnd),
                planVersion,
                Timestamp.from(windowStart));
    }
}
