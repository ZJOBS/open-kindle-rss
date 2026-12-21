package com.openkindlerss.delivery.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.openkindlerss.delivery.application.DeliveryBatchCreationResult;
import com.openkindlerss.delivery.application.DeliveryBatchDetailView;
import com.openkindlerss.delivery.application.DeliveryBatchPageView;
import com.openkindlerss.delivery.application.DeliveryBatchService;
import com.openkindlerss.delivery.application.DeliveryPlanService;
import com.openkindlerss.delivery.application.DeliveryPlanView;
import com.openkindlerss.delivery.application.DeliveryPreviewService;
import com.openkindlerss.delivery.application.DeliveryPreviewView;
import com.openkindlerss.identity.application.AuthenticatedSession;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户投递计划、只读候选预览与批次 API。
 *
 * <p>所有端点由全局认证拦截器保护，写端点受 CSRF 校验；计划与批次归属由会话用户 ID 约束。
 * 预览不创建批次、不改变计划，也不触发任何邮件发送；手动批次登记复用相同候选与规则语义，
 * 只写入批次与不可变条目快照。SMTP secret 不通过本 API 接收或返回。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1")
public class DeliveryController {

    /** 手动创建批次的幂等请求头，值必须为 UUID，映射到 trigger_request_id。 */
    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final DeliveryPlanService planService;
    private final DeliveryPreviewService previewService;
    private final DeliveryBatchService batchService;

    public DeliveryController(
        DeliveryPlanService planService,
        DeliveryPreviewService previewService,
        DeliveryBatchService batchService) {
        this.planService = planService;
        this.previewService = previewService;
        this.batchService = batchService;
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

    @PostMapping("/delivery/batches")
    ResponseEntity<DeliveryBatchDetailView> createBatch(
        AuthenticatedSession session,
        @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
        @RequestBody(required = false) CreateBatchRequest request) {
        String at = request == null ? null : request.at();
        DeliveryBatchCreationResult result =
            batchService.createManual(session.userId(), idempotencyKey, at);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.detail());
    }

    @GetMapping("/delivery/batches")
    DeliveryBatchPageView listBatches(
        AuthenticatedSession session,
        @RequestParam(required = false) Integer limit,
        @RequestParam(required = false) String cursor) {
        return batchService.list(session.userId(), limit, cursor);
    }

    @GetMapping("/delivery/batches/{id}")
    DeliveryBatchDetailView batchDetail(
        AuthenticatedSession session, @PathVariable UUID id) {
        return batchService.detail(session.userId(), id);
    }

    @PostMapping("/delivery/batches/{id}/cancel")
    DeliveryBatchDetailView cancelBatch(
        AuthenticatedSession session, @PathVariable UUID id) {
        return batchService.cancel(session.userId(), id);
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

    public record CreateBatchRequest(String at) {
    }

    public record PlanResponse(DeliveryPlanView plan) {
    }
}
