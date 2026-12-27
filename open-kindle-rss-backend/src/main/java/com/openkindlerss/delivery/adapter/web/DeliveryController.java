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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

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
@Tag(name = "投递与 EPUB", description = "投递计划、只读候选预览、EPUB 批次管理、显式发送与下载")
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
    @Operation(
        operationId = "getDeliveryPlan",
        summary = "读取当前用户投递计划",
        description = "返回脱敏收件邮箱、时区、本地时间、窗口策略与计划版本；尚未配置时返回 404。")
    PlanResponse getPlan(AuthenticatedSession session) {
        return new PlanResponse(planService.get(session.userId()));
    }

    @PutMapping("/delivery-plan")
    @Operation(
        operationId = "saveDeliveryPlan",
        summary = "保存当前用户投递计划",
        description = "校验收件邮箱、IANA 时区、本地时间与受白名单约束的调度配置后保存；"
            + "首次创建 planVersion=1，之后每次保存递增版本。")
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
    @Operation(
        operationId = "previewDelivery",
        summary = "只读预览投递候选",
        description = "按当前计划窗口与过滤规则计算候选条目与体积估算；不创建批次、不修改计划、不发送邮件。")
    ResponseEntity<DeliveryPreviewView> preview(
        AuthenticatedSession session,
        @RequestBody(required = false) PreviewRequest request) {
        String at = request == null ? null : request.at();
        return ResponseEntity.ok(previewService.preview(session.userId(), at));
    }

    @PostMapping("/delivery/batches")
    @Operation(
        operationId = "createDeliveryBatch",
        summary = "手动登记 EPUB 批次",
        description = "按当前计划窗口创建不可变候选快照并登记批次；通过 Idempotency-Key 请求头保证幂等，"
            + "新建返回 201，命中幂等键返回已有批次 200。")
    ResponseEntity<DeliveryBatchDetailView> createBatch(
        AuthenticatedSession session,
        @Parameter(
            description = "幂等键（UUID）；同一用户相同键重复创建时返回既有批次",
            example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
        @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
        @RequestBody(required = false) CreateBatchRequest request) {
        String at = request == null ? null : request.at();
        DeliveryBatchCreationResult result =
            batchService.createManual(session.userId(), idempotencyKey, at);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.detail());
    }

    @GetMapping("/delivery/batches")
    @Operation(
        operationId = "listDeliveryBatches",
        summary = "分页列出投递批次",
        description = "按创建时间倒序返回当前用户的批次摘要，不暴露内部存储路径或存储凭据。")
    DeliveryBatchPageView listBatches(
        AuthenticatedSession session,
        @Parameter(description = "每页数量上限；缺省使用服务端默认值")
        @RequestParam(required = false) Integer limit,
        @Parameter(description = "上一页返回的 opaque 游标；首页不传")
        @RequestParam(required = false) String cursor) {
        return batchService.list(session.userId(), limit, cursor);
    }

    @GetMapping("/delivery/batches/{id}")
    @Operation(
        operationId = "getDeliveryBatch",
        summary = "读取批次详情",
        description = "返回当前用户的批次摘要、不可变条目快照与投递尝试列表；不存在或不属于当前用户时返回 404。")
    DeliveryBatchDetailView batchDetail(
        AuthenticatedSession session,
        @Parameter(description = "批次主键") @PathVariable UUID id) {
        return batchService.detail(session.userId(), id);
    }

    @PostMapping("/delivery/batches/{id}/cancel")
    @Operation(
        operationId = "cancelDeliveryBatch",
        summary = "取消等待中的批次",
        description = "仅允许取消尚未开始构建的批次；取消后返回批次详情。")
    DeliveryBatchDetailView cancelBatch(
        AuthenticatedSession session,
        @Parameter(description = "批次主键") @PathVariable UUID id) {
        return batchService.cancel(session.userId(), id);
    }

    /**
     * 显式发送当前用户 READY 批次；对已结束批次需请求体 {@code {"confirmResend":true}}
     * 才创建带来源审计的新批次重发，绝不自动盲目重发。
     */
    @PostMapping("/delivery/batches/{id}/send")
    @Operation(
        operationId = "sendDeliveryBatch",
        summary = "发送 READY 批次或确认重发",
        description = "对 READY 批次立即执行 SMTP 发送；对已结束批次需显式提交 confirmResend=true，"
            + "克隆原快照创建新批次重发并保留来源审计。新建重发返回 201，直接发送返回 200。")
    ResponseEntity<DeliveryBatchDetailView> sendBatch(
        AuthenticatedSession session,
        @Parameter(description = "批次主键") @PathVariable UUID id,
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
    @Operation(
        operationId = "downloadDeliveryBatch",
        summary = "下载批次 EPUB",
        description = "受保护下载当前用户已生成的 EPUB 文件，响应禁止缓存且不暴露内部存储路径。")
    ResponseEntity<byte[]> downloadBatch(
        AuthenticatedSession session,
        @Parameter(description = "批次主键") @PathVariable UUID id) {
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

    @Schema(description = "保存投递计划请求")
    public record PutPlanRequest(
        @Schema(description = "是否启用定时投递；缺省或 null 按 false 处理")
        Boolean enabled,
        @Schema(description = "Kindle 收件邮箱；保存后响应仅返回脱敏值")
        String kindleEmail,
        @Schema(description = "IANA 时区 ID，不接受固定偏移", example = "Asia/Shanghai")
        String timezone,
        @Schema(description = "本地投递时间，ISO 本地时间且要求整秒", example = "08:30:00")
        String localTime,
        @Schema(description = "调度配置；当前仅支持 windowPolicy=DAILY_V1，缺省使用默认窗口策略")
        JsonNode scheduleConfig) {
    }

    @Schema(name = "DeliveryPreviewRequest", description = "投递预览请求；缺省请求体使用服务端当前时刻")
    public record PreviewRequest(
        @Schema(description = "带偏移的 ISO-8601 时间戳；缺省时使用服务端当前时刻")
        String at) {
    }

    @Schema(description = "手动创建批次请求；缺省请求体使用服务端当前时刻")
    public record CreateBatchRequest(
        @Schema(description = "带偏移的 ISO-8601 时间戳；缺省时使用服务端当前时刻")
        String at) {
    }

    @Schema(description = "批次发送或确认重发请求")
    public record SendBatchRequest(
        @Schema(description = "是否确认对已结束批次重发；仅在需要重发时设为 true")
        Boolean confirmResend) {
    }

    @Schema(description = "当前用户投递计划响应")
    public record PlanResponse(
        @Schema(description = "投递计划视图") DeliveryPlanView plan) {
    }
}
