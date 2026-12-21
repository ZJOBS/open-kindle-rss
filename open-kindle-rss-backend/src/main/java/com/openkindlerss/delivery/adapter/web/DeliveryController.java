package com.openkindlerss.delivery.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.openkindlerss.delivery.application.DeliveryPlanService;
import com.openkindlerss.delivery.application.DeliveryPlanView;
import com.openkindlerss.delivery.application.DeliveryPreviewService;
import com.openkindlerss.delivery.application.DeliveryPreviewView;
import com.openkindlerss.identity.application.AuthenticatedSession;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户投递计划与只读候选预览 API。
 *
 * <p>所有端点由全局认证拦截器保护，写端点受 CSRF 校验；计划归属由会话用户 ID 约束。
 * 预览不创建批次、不改变计划，也不触发任何邮件发送。SMTP secret 不通过本 API 接收或返回。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1")
public class DeliveryController {

    private final DeliveryPlanService planService;
    private final DeliveryPreviewService previewService;

    public DeliveryController(
        DeliveryPlanService planService, DeliveryPreviewService previewService) {
        this.planService = planService;
        this.previewService = previewService;
    }

    @GetMapping("/delivery-plan")
    PlanResponse getPlan(AuthenticatedSession session) {
        return new PlanResponse(planService.get(session.userId()));
    }

    @PutMapping("/delivery-plan")
    PlanResponse savePlan(
        AuthenticatedSession session, @RequestBody PutPlanRequest request) {
        DeliveryPlanView saved = planService.save(
            session.userId(),
            request.enabled(),
            request.kindleEmail(),
            request.timezone(),
            request.localTime(),
            request.scheduleConfig());
        return new PlanResponse(saved);
    }

    @PostMapping("/delivery/preview")
    ResponseEntity<DeliveryPreviewView> preview(
        AuthenticatedSession session,
        @RequestBody(required = false) PreviewRequest request) {
        String at = request == null ? null : request.at();
        return ResponseEntity.ok(previewService.preview(session.userId(), at));
    }

    public record PutPlanRequest(
        Boolean enabled,
        String kindleEmail,
        String timezone,
        String localTime,
        JsonNode scheduleConfig) {
    }

    public record PreviewRequest(String at) {
    }

    public record PlanResponse(DeliveryPlanView plan) {
    }
}
