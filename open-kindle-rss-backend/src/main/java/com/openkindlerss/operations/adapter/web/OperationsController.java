package com.openkindlerss.operations.adapter.web;

import com.openkindlerss.delivery.application.DeliverySafetyService;
import com.openkindlerss.delivery.application.DeliverySafetyStatus;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.operations.application.RecoveryReport;
import com.openkindlerss.operations.application.RecoveryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运维恢复与自动投递安全门控 API。
 *
 * <p>所有端点由全局认证拦截器保护，写端点受 CSRF 校验；批次计数按当前会话用户隔离，
 * 安全门控本身为实例级开关，由允许登录的部署操作者显式暂停/确认后恢复。恢复扫描仅保守把
 * 过期 {@code SENDING} 核对为 {@code UNCERTAIN}，不自动重发任何邮件。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/operations")
@Tag(name = "运维与恢复", description = "自动投递安全门控、人工核查恢复与恢复作业扫描")
public class OperationsController {

    private final DeliverySafetyService safetyService;
    private final RecoveryService recoveryService;

    public OperationsController(
        DeliverySafetyService safetyService, RecoveryService recoveryService) {
        this.safetyService = safetyService;
        this.recoveryService = recoveryService;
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

    @PostMapping("/recovery/run")
    @Operation(
        operationId = "runRecoveryScan",
        summary = "立即执行一次恢复扫描",
        description = "统计过期轮询/正文/构建租约，并将受批量上限约束的过期或缺失租约 SENDING 批次保守核对为 "
            + "UNCERTAIN；不发送邮件、不自动重发 UNCERTAIN 批次。")
    RecoveryReport runRecoveryScan() {
        return recoveryService.runDue();
    }

    @Schema(description = "恢复自动投递请求；必须显式确认已人工核查积压批次与 UNCERTAIN 批次")
    public record ResumeDeliveryAutomationRequest(
        @Schema(description = "是否确认已核查积压批次；必须为 true 才能恢复自动投递")
        Boolean confirmBacklogReviewed) {
    }
}
