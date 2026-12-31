package com.openkindlerss.operations.application;

import com.openkindlerss.catalog.application.FeedSourceStatusSummary;
import com.openkindlerss.content.application.ArticleContentStatusSummary;
import com.openkindlerss.delivery.application.DeliverySafetyStatus;
import com.openkindlerss.mail.application.MailConfigurationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * 运维状态与指标摘要响应。
 *
 * <p>只读汇总实例与当前用户可见的运行状态：Quartz 调度器状态、自动作业配置开关、Feed 源
 * 状态与失败计数、正文抓取积压、自动投递安全门控与当前用户批次计数、SMTP 配置存在性、
 * 存储卷容量、最近备份时间过期可见性及最近一次清理审计摘要。不包含邮箱、正文、令牌、
 * 敏感密钥、Feed URL 或存储路径，不公开 Actuator 详细端点，也不修改任何业务状态。
 *
 * @param observedAt     摘要生成时间（UTC）
 * @param scheduler      Quartz 调度器状态摘要
 * @param automation     各自动作业配置开关状态
 * @param feeds          Feed 源状态与轮询失败/过期租约摘要
 * @param content        正文各状态与过期抓取租约摘要
 * @param deliverySafety 自动投递安全门控状态与当前用户批次计数
 * @param mail           SMTP 配置存在性摘要
 * @param storage        存储卷容量摘要
 * @param backup         最近备份时间与过期可见性摘要
 * @param latestCleanup  最近一次清理运行审计摘要；尚无记录时为空
 * @author zhangjie
 */
@Schema(description = "运维状态与指标摘要；仅含计数、布尔标志与时间，不含邮箱、正文、令牌、敏感密钥或路径")
public record OperationsStatus(
    @Schema(description = "摘要生成时间（UTC）") Instant observedAt,
    @Schema(description = "Quartz 调度器运行状态与作业/触发器摘要") SchedulerStatus scheduler,
    @Schema(description = "自动轮询、正文抓取、自动投递、恢复与清理配置开关状态") AutomationFlags automation,
    @Schema(description = "Feed 源状态与轮询失败/过期租约摘要") FeedSourceStatusSummary feeds,
    @Schema(description = "正文各状态与过期抓取租约摘要") ArticleContentStatusSummary content,
    @Schema(description = "自动投递安全门控状态与当前会话用户各状态批次计数") DeliverySafetyStatus deliverySafety,
    @Schema(description = "SMTP 配置存在性摘要") MailConfigurationStatus mail,
    @Schema(description = "EPUB artifact 与临时目录所在存储卷容量摘要") StorageStatusSummary storage,
    @Schema(description = "最近备份时间、允许最大间隔与是否过期摘要") BackupStatusSummary backup,
    @Schema(description = "最近一次清理运行审计摘要；尚无清理运行时为空") CleanupRunSummary latestCleanup) {
}
