package com.openkindlerss.operations.adapter.persistence;

import com.openkindlerss.operations.application.CleanupAuditRecord;
import com.openkindlerss.operations.application.CleanupAuditStore;
import com.openkindlerss.operations.application.CleanupCategoryResult;
import com.openkindlerss.operations.application.CleanupRunReport;

import java.sql.Timestamp;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 清理运行审计表的 JDBC 持久化适配器。
 *
 * <p>仅写入模式、触发方式、操作者用户 ID、运行时间、批量上限、各类别候选/实际处理计数与
 * 失败总数，不保存正文、邮箱、令牌或 artifact 存储路径。
 *
 * @author zhangjie
 */
@Component
public class JdbcCleanupAuditStore implements CleanupAuditStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcCleanupAuditStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(CleanupAuditRecord record) {
        CleanupRunReport report = record.report();
        jdbcTemplate.update(
            "INSERT INTO app.cleanup_run ("
                + "id, mode, trigger_type, actor_user_id, batch_size, started_at, finished_at, "
                + "login_token_candidates, login_token_affected, "
                + "session_candidates, session_affected, "
                + "poll_run_candidates, poll_run_affected, "
                + "article_content_candidates, article_content_affected, "
                + "feed_entry_candidates, feed_entry_affected, "
                + "artifact_candidates, artifact_affected, failures"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            record.runId(),
            record.mode().name(),
            record.triggerType().name(),
            record.actorUserId(),
            record.batchSize(),
            Timestamp.from(record.startedAt()),
            Timestamp.from(record.finishedAt()),
            count(report.loginTokens(), false),
            count(report.loginTokens(), true),
            count(report.sessions(), false),
            count(report.sessions(), true),
            count(report.pollRuns(), false),
            count(report.pollRuns(), true),
            count(report.articleContents(), false),
            count(report.articleContents(), true),
            count(report.feedEntries(), false),
            count(report.feedEntries(), true),
            count(report.artifacts(), false),
            count(report.artifacts(), true),
            report.failures());
    }

    private static int count(CleanupCategoryResult result, boolean affected) {
        return affected ? result.affectedCount() : result.candidateCount();
    }
}
