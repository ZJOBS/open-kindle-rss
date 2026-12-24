package com.openkindlerss.delivery.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.openkindlerss.delivery.application.DeliveryBatchCreationResult;
import com.openkindlerss.delivery.application.DeliveryBatchDetailView;
import com.openkindlerss.delivery.application.DeliveryBatchDownloadService;
import com.openkindlerss.delivery.application.DeliveryBatchPageView;
import com.openkindlerss.delivery.application.DeliveryBatchSendResult;
import com.openkindlerss.delivery.application.DeliveryBatchSendService;
import com.openkindlerss.delivery.application.DeliveryBatchService;
import com.openkindlerss.delivery.application.DeliveryEpubDownload;
import com.openkindlerss.delivery.application.DeliveryPlanService;
import com.openkindlerss.delivery.application.DeliveryPlanView;
import com.openkindlerss.delivery.application.DeliveryPreviewService;
import com.openkindlerss.delivery.application.DeliveryPreviewView;
import com.openkindlerss.identity.application.AuthenticatedSession;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

    private static final MediaType EPUB_MEDIA_TYPE = MediaType.parseMediaType("application/epub+zip");

    private final DeliveryPlanService planService;
    private final DeliveryPreviewService previewService;
    private final DeliveryBatchService batchService;
    private final DeliveryBatchSendService sendService;
    private final DeliveryBatchDownloadService downloadService;

    public DeliveryController(
        DeliveryPlanService planService,
        DeliveryPreviewService previewService,
        DeliveryBatchService batchService,
        DeliveryBatchSendService sendService,
        DeliveryBatchDownloadService downloadService) {
        this.planService = planService;
        this.previewService = previewService;
        this.batchService = batchService;
        this.sendService = sendService;
        this.downloadService = downloadService;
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

    /**
     * 显式发送当前用户 READY 批次；对已结束批次需请求体 {@code {"confirmResend":true}}
     * 才创建带来源审计的新批次重发，绝不自动盲目重发。
     */
    @PostMapping("/delivery/batches/{id}/send")
    ResponseEntity<DeliveryBatchDetailView> sendBatch(
        AuthenticatedSession session,
        @PathVariable UUID id,
        @RequestBody(required = false) SendBatchRequest request) {
        boolean confirmResend = request != null && Boolean.TRUE.equals(request.confirmResend());
        DeliveryBatchSendResult result =
            sendService.send(session.userId(), id, confirmResend);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.detail());
    }

    /**
     * 受保护下载当前用户的已生成 EPUB；不暴露内部 artifact 路径，响应禁止缓存。
     */
    @GetMapping("/delivery/batches/{id}/download")
    ResponseEntity<byte[]> downloadBatch(
        AuthenticatedSession session, @PathVariable UUID id) {
        DeliveryEpubDownload download = downloadService.download(session.userId(), id);
        byte[] bytes = download.bytes();
        // Cache-Control: private, no-store 由 SecurityHeadersFilter 对下载路径统一设置，避免重复响应头。
        return ResponseEntity.ok()
            .contentType(EPUB_MEDIA_TYPE)
            .contentLength(bytes.length)
            .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(download.fileName()))
            .body(bytes);
    }

    private static String contentDisposition(String rawFileName) {
        String ascii = asciiSafeFileName(rawFileName);
        String encoded = URLEncoder.encode(rawFileName, StandardCharsets.UTF_8)
            .replace("+", "%20");
        return "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }

    private static String asciiSafeFileName(String rawFileName) {
        StringBuilder builder = new StringBuilder();
        if (rawFileName != null) {
            for (int index = 0; index < rawFileName.length() && builder.length() < 120; index++) {
                char ch = rawFileName.charAt(index);
                if ((ch >= 'a' && ch <= 'z')
                    || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '.'
                    || ch == '_'
                    || ch == '-') {
                    builder.append(ch);
                } else {
                    builder.append('_');
                }
            }
        }
        String candidate = builder.toString();
        while (candidate.startsWith(".")) {
            candidate = "_" + candidate.substring(1);
        }
        if (candidate.isBlank()) {
            candidate = "book";
        }
        if (!candidate.endsWith(".epub")) {
            candidate = candidate + ".epub";
        }
        return candidate;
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

    public record SendBatchRequest(Boolean confirmResend) {
    }

    public record PlanResponse(DeliveryPlanView plan) {
    }
}
