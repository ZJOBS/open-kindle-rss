package com.openkindlerss.operations.adapter.web;

import com.openkindlerss.delivery.application.DeliveryBacklogService;
import com.openkindlerss.delivery.application.DeliveryBacklogStatus;
import com.openkindlerss.delivery.application.DeliverySafetyService;
import com.openkindlerss.delivery.application.DeliverySafetyStatus;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.operations.application.CleanupRunReport;
import com.openkindlerss.operations.application.OperationsCleanupService;
import com.openkindlerss.operations.application.OperationsDiagnostics;
import com.openkindlerss.operations.application.OperationsDiagnosticsService;
import com.openkindlerss.operations.application.OperationsStatus;
import com.openkindlerss.operations.application.OperationsStatusService;
import com.openkindlerss.operations.application.PrivacyDeletionPreview;
import com.openkindlerss.operations.application.PrivacyDeletionReport;
import com.openkindlerss.operations.application.RecoveryReport;
import com.openkindlerss.operations.application.RecoveryService;
import com.openkindlerss.operations.application.UserPrivacyDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运维恢复、自动投递安全门控与数据保留期清理 API。
 *
 * <p>所有端点由全局认证拦截器保护，写端点受 CSRF 校验；批次计数按当前会话用户隔离，
 * 安全门控本身为实例级开关，由允许登录的部署操作者显式暂停/确认后恢复。恢复扫描仅保守把
 * 过期 {@code SENDING} 核对为 {@code UNCERTAIN}，不自动重发任何邮件。清理端点的 dry-run
 * 只统计并列出候选，显式清理必须提交 {@code confirmApply=true} 且不会清理收藏、未完成/
 * {@code UNCERTAIN} 批次引用内容或非终态批次 artifact。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/operations")
@Tag(
    name = "运维与恢复",
    description = "自动投递安全门控、人工核查恢复、恢复作业扫描与数据保留期清理")
public class OperationsController {

    private final DeliverySafetyService safetyService;
    private final DeliveryBacklogService backlogService;
    private final RecoveryService recoveryService;
    private final OperationsCleanupService cleanupService;
    private final OperationsStatusService statusService;
    private final OperationsDiagnosticsService diagnosticsService;
    private final UserPrivacyDeletionService privacyDeletionService;

    public OperationsController(
        DeliverySafetyService safetyService,
        DeliveryBacklogService backlogService,
        RecoveryService recoveryService,
        OperationsCleanupService cleanupService,
        OperationsStatusService statusService,
        OperationsDiagnosticsService diagnosticsService,
        UserPrivacyDeletionService privacyDeletionService) {
        this.safetyService = safetyService;
        this.backlogService = backlogService;
        this.recoveryService = recoveryService;
        this.cleanupService = cleanupService;
        this.statusService = statusService;
        this.diagnosticsService = diagnosticsService;
        this.privacyDeletionService = privacyDeletionService;
    }

    @GetMapping("/status")
    @Operation(
        operationId = "getOperationsStatus",
        summary = "读取运维状态与指标摘要",
        description = "只读汇总 Quartz 调度器运行状态与作业/触发器计数、自动作业配置开关、Feed 源状态与"
            + "失败/过期租约计数、正文各状态与抓取积压、自动投递门控与当前用户批次计数、SMTP 配置"
            + "存在性、存储卷容量、最近备份时间与过期可见性（状态文件缺失或非法时标记不可用且过期，"
            + "不伪造时间、不返回路径）及最近一次清理审计摘要；响应不含邮箱、正文、令牌、敏感密钥或路径，"
            + "不公开 Actuator 详细指标，不修改任何状态。")
    OperationsStatus getOperationsStatus(AuthenticatedSession session) {
        return statusService.statusForUser(session.userId());
    }

    @GetMapping("/diagnostics")
    @Operation(
        operationId = "getOperationsDiagnostics",
        summary = "读取脱敏运维诊断摘要",
        description = "只读汇总应用名称/构建版本/Java 版本、数据库可达性与产品版本、Flyway 当前迁移版本/"
            + "已应用数与待应用数/是否最新、liveness/readiness 健康探针状态码、Quartz 调度器状态及既有"
            + "运维状态摘要；不包含邮箱、正文、令牌、敏感密钥、JDBC 连接串、完整 URL、存储路径或异常"
            + "详情，不公开 Actuator 明细端点，不修改任何状态；各观测点读取失败时独立降级。")
    OperationsDiagnostics getOperationsDiagnostics(AuthenticatedSession session) {
        return diagnosticsService.diagnosticsForUser(session.userId());
    }

    @GetMapping("/delivery-safety")
    @Operation(
        operationId = "getDeliverySafety",
        summary = "读取自动投递安全门控与积压摘要",
        description = "返回实例级自动投递暂停状态、暂停原因、最近恢复信息与当前用户各状态投递批次数量；"
            + "用于备份恢复后人工核查积压批次。")
    DeliverySafetyStatus getDeliverySafety(AuthenticatedSession session) {
        return safetyService.statusForUser(session.userId());
    }

    @PostMapping("/delivery-safety/pause")
    @Operation(
        operationId = "pauseDeliveryAutomation",
        summary = "暂停自动投递",
        description = "持久暂停自动计划扫描、自动构建与自动发送并记录审计事件；已暂停时幂等返回当前状态，"
            + "手动批次与手动发送端点不受影响。")
    DeliverySafetyStatus pauseDeliveryAutomation(AuthenticatedSession session) {
        return safetyService.pauseByUser(session.userId());
    }

    @PostMapping("/delivery-safety/resume")
    @Operation(
        operationId = "resumeDeliveryAutomation",
        summary = "确认核查积压后恢复自动投递",
        description = "仅在请求体显式提交 confirmBacklogReviewed=true 且不存在 SENDING 批次时恢复自动投递，"
            + "记录操作者审计与 UNCERTAIN 批次数量快照；不自动重发 UNCERTAIN 批次。")
    DeliverySafetyStatus resumeDeliveryAutomation(
        AuthenticatedSession session,
        @RequestBody(required = false) ResumeDeliveryAutomationRequest request) {
        boolean confirmed = request != null && Boolean.TRUE.equals(request.confirmBacklogReviewed());
        return safetyService.resumeByUser(session.userId(), confirmed);
    }

    @GetMapping("/delivery-backlog")
    @Operation(
        operationId = "getDeliveryBacklog",
        summary = "读取自动投递跨窗口积压摘要",
        description = "只读返回当前会话用户投递计划的下一待处理原计划窗口、允许自动追赶的最大积压窗口数、"
            + "当前到期未处理窗口数、是否因积压超过阈值而挂起自动推进、挂起时间、最近人工释放水位与"
            + "最近释放时间；不包含邮箱、正文、artifact 路径或凭据，不修改任何状态。")
    DeliveryBacklogStatus getDeliveryBacklog(AuthenticatedSession session) {
        return backlogService.statusForUser(session.userId());
    }

    @PostMapping("/delivery-backlog/release")
    @Operation(
        operationId = "releaseDeliveryBacklog",
        summary = "确认核查积压后释放当前计划的积压挂起",
        description = "必须显式提交 confirmBacklogReviewed=true，否则返回 409 "
            + "DELIVERY_BACKLOG_CONFIRMATION_REQUIRED；在事务内锁定当前用户计划，记录最近人工释放水位与"
            + "当时到期窗口数审计并清除积压挂起标记，随后自动调度仍按原计划窗口逐轮逐窗口补处理。"
            + "未配置计划返回 404 DELIVERY_PLAN_NOT_FOUND；未处于积压挂起时幂等返回当前摘要且不写审计；"
            + "不解除实例级自动投递安全门控，不发送或重发任何批次。")
    DeliveryBacklogStatus releaseDeliveryBacklog(
        AuthenticatedSession session,
        @RequestBody(required = false) ReleaseDeliveryBacklogRequest request) {
        boolean confirmed = request != null && Boolean.TRUE.equals(request.confirmBacklogReviewed());
        return backlogService.releaseForUser(session.userId(), confirmed);
    }

    @PostMapping("/recovery/run")
    @Operation(
        operationId = "runRecoveryScan",
        summary = "立即执行一次恢复扫描",
        description = "统计过期轮询/正文/构建租约，并将受批量上限约束的过期或缺失租约 SENDING 批次保守核对为 "
            + "UNCERTAIN；不发送邮件、不自动重发 UNCERTAIN 批次。")
    RecoveryReport runRecoveryScan() {
        return recoveryService.runDue();
    }

    @PostMapping("/cleanup/dry-run")
    @Operation(
        operationId = "runCleanupDryRun",
        summary = "执行一次数据、artifact 与临时文件清理 dry-run",
        description = "按独立保留期统计过期登录令牌/会话/已完成轮询记录、可清理正文载荷与 Feed 条目、"
            + "终态批次 EPUB artifact 以及受控目录遗留写入临时文件，返回各类别候选总数与最多批量上限个"
            + "内部 UUID；不删除或修改任何数据，不清理收藏、未完成/UNCERTAIN 批次引用内容、"
            + "非终态批次产物或非匹配临时文件，不返回路径。")
    CleanupRunReport runCleanupDryRun(AuthenticatedSession session) {
        return cleanupService.dryRunManual(session.userId());
    }

    @PostMapping("/cleanup/apply")
    @Operation(
        operationId = "applyCleanup",
        summary = "显式确认后执行数据、artifact 与临时文件清理",
        description = "必须显式提交 confirmApply=true 才执行；按保留期逐项重新校验保护条件后清理，"
            + "跳过收藏、任何投递批次快照引用条目、进行中正文以及未完成/UNCERTAIN 批次引用内容与产物；"
            + "临时文件仅删除受控目录内本应用命名且超过保留期的普通文件，不跟随符号链接、不删除目录或"
            + "非匹配文件；单项异常隔离并计入失败数；清理结果写入审计表且不记录路径。")
    CleanupRunReport applyCleanup(
        AuthenticatedSession session,
        @RequestBody(required = false) CleanupApplyRequest request) {
        boolean confirmed = request != null && Boolean.TRUE.equals(request.confirmApply());
        return cleanupService.applyManual(session.userId(), confirmed);
    }

    @GetMapping("/privacy/deletion-preview")
    @Operation(
        operationId = "previewMyDataDeletion",
        summary = "只读预检当前用户隐私删除范围",
        description = "统计当前会话用户将被删除的登录令牌、会话、订阅与分组、过滤规则、收藏、投递计划/"
            + "批次/条目快照/尝试/自动调度记录/积压释放审计与 EPUB artifact 文件数量；只返回计数，"
            + "不含邮箱、姓名、正文、令牌或路径，不删除文件、不修改任何数据，也不影响共享来源、"
            + "条目、正文或其他用户数据。")
    PrivacyDeletionPreview previewMyDataDeletion(AuthenticatedSession session) {
        return privacyDeletionService.previewForUser(session.userId());
    }

    @PostMapping("/privacy/delete")
    @Operation(
        operationId = "deleteMyPersonalData",
        summary = "显式确认后删除当前用户个人数据",
        description = "必须显式提交 confirmDelete=true，否则返回 409 PRIVACY_DELETION_CONFIRMATION_REQUIRED "
            + "且不修改任何数据；存在 BUILDING 或 SENDING 投递批次返回 409 PRIVACY_DELETION_IN_PROGRESS，"
            + "受控 EPUB artifact 无法安全删除返回 409 PRIVACY_DELETION_ARTIFACT_FAILED 且不修改数据库。"
            + "成功后在同一事务删除当前用户的个人数据与受控 artifact、匿名停用账号并写入仅含计数的"
            + "隐私删除审计；共享 FeedSource/FeedEntry/正文与其他用户数据保持不变，当前会话随删除失效。")
    PrivacyDeletionReport deleteMyPersonalData(
        AuthenticatedSession session,
        @RequestBody(required = false) DeleteMyPersonalDataRequest request) {
        boolean confirmed = request != null && Boolean.TRUE.equals(request.confirmDelete());
        return privacyDeletionService.deleteForUser(session.userId(), confirmed);
    }

    @Schema(description = "恢复自动投递请求；必须显式确认已人工核查积压批次与 UNCERTAIN 批次")
    public record ResumeDeliveryAutomationRequest(
        @Schema(description = "是否确认已核查积压批次；必须为 true 才能恢复自动投递")
        Boolean confirmBacklogReviewed) {
    }

    @Schema(description = "释放自动投递跨窗口积压挂起请求；必须显式确认已人工核查积压窗口与待处理批次")
    public record ReleaseDeliveryBacklogRequest(
        @Schema(description = "是否确认已人工核查跨窗口积压；必须为 true 才能释放，否则返回 409")
        Boolean confirmBacklogReviewed) {
    }

    @Schema(description = "执行清理请求；必须显式确认后才允许破坏性清理")
    public record CleanupApplyRequest(
        @Schema(description = "是否确认执行清理；必须为 true 才执行，否则返回 409 CLEANUP_CONFIRMATION_REQUIRED")
        Boolean confirmApply) {
    }

    @Schema(description = "删除当前用户个人数据请求；必须显式确认已了解删除不可逆")
    public record DeleteMyPersonalDataRequest(
        @Schema(description = "是否确认不可逆删除当前用户个人数据并停用账号；必须为 true，否则返回 409")
        Boolean confirmDelete) {
    }
}
