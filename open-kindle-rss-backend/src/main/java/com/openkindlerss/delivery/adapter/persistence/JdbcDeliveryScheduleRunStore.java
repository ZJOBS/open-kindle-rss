package com.openkindlerss.delivery.adapter.persistence;

import com.openkindlerss.delivery.application.DeliveryScheduleRunStore;
import com.openkindlerss.delivery.domain.DeliveryScheduleRun;

import java.sql.Timestamp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 自动投递计划窗口处理记录 JDBC 持久化适配器。
 *
 * <p>记录只保存用户 ID、窗口、计划版本、结果与批次 ID，不保存收件邮箱、正文或
 * SMTP 凭据；外键保持 NO ACTION，清理时由 Java 业务层显式处理。
 *
 * @author zhangjie
 */
@Component
public class JdbcDeliveryScheduleRunStore implements DeliveryScheduleRunStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliveryScheduleRunStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(DeliveryScheduleRun run) {
        jdbcTemplate.update(
            "INSERT INTO app.delivery_schedule_run ("
                + "id, user_id, plan_version, window_start, window_end, outcome, batch_id, processed_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            run.id(),
            run.userId(),
            run.planVersion(),
            Timestamp.from(run.windowStart()),
            Timestamp.from(run.windowEnd()),
            run.outcome().name(),
            run.batchId(),
            Timestamp.from(run.processedAt()));
    }
}
