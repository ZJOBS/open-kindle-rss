package com.openkindlerss.subscription.adapter.web;

import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.ingestion.application.FeedPollService;
import com.openkindlerss.ingestion.application.PollOutcome;
import com.openkindlerss.subscription.application.SubscriptionBulkService;
import com.openkindlerss.subscription.application.SubscriptionService;
import com.openkindlerss.subscription.application.SubscriptionStatusView;
import com.openkindlerss.subscription.application.SubscriptionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户订阅管理 API。
 *
 * <p>所有端点由全局认证拦截器保护；写端点受 CSRF 校验。资源归属始终由会话用户 ID 约束，
 * 不存在或不属于当前用户时统一返回 404。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/subscriptions")
@Tag(name = "订阅管理", description = "当前用户订阅列表、创建、更新、取消、批量操作与刷新")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;
    private final SubscriptionBulkService bulkService;
    private final FeedPollService feedPollService;

    public SubscriptionController(
        SubscriptionService subscriptionService,
        SubscriptionBulkService bulkService,
        FeedPollService feedPollService) {
        this.subscriptionService = subscriptionService;
        this.bulkService = bulkService;
        this.feedPollService = feedPollService;
    }

    @GetMapping
    @Operation(
        operationId = "listSubscriptions",
        summary = "列出当前用户订阅",
        description = "返回当前用户全部订阅及其共享来源展示与最近轮询信息。")
    SubscriptionListResponse list(AuthenticatedSession session) {
        return new SubscriptionListResponse(
            subscriptionService.list(session.userId()));
    }

    @PostMapping
    @Operation(
        operationId = "createSubscription",
        summary = "订阅共享来源",
        description = "为当前用户创建或恢复订阅；本次新建返回 201，已存在并更新时返回 200。")
    ResponseEntity<CreateResponse> create(
        AuthenticatedSession session, @Valid @RequestBody CreateRequest request) {
        SubscriptionService.CreateResult result = subscriptionService.create(
            session.userId(), request.feedSourceId(), request.displayName());
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(new CreateResponse(result.subscription(), result.created()));
    }

    @PatchMapping("/{id}")
    @Operation(
        operationId = "updateSubscription",
        summary = "更新订阅设置",
        description = "更新当前用户订阅的启用状态或显示名称；不存在或不属于当前用户时返回 404。")
    SubscriptionResponse update(
        AuthenticatedSession session,
        @Parameter(description = "订阅主键") @PathVariable UUID id,
        @Valid @RequestBody UpdateRequest request) {
        return new SubscriptionResponse(subscriptionService.update(
            session.userId(), id, request.enabled(), request.displayName()));
    }

    @DeleteMapping("/{id}")
    @Operation(
        operationId = "deleteSubscription",
        summary = "取消订阅",
        description = "删除当前用户的订阅关系；不存在或不属于当前用户时返回 404。")
    ResponseEntity<Void> delete(
        AuthenticatedSession session,
        @Parameter(description = "订阅主键") @PathVariable UUID id) {
        subscriptionService.delete(session.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/bulk")
    @Operation(
        operationId = "bulkSubscriptions",
        summary = "批量执行订阅操作",
        description = "按输入顺序逐项执行 SUBSCRIBE、UNSUBSCRIBE 或 UPDATE；每项独立事务并返回逐项结果，允许部分成功。")
    BulkResponse bulk(AuthenticatedSession session, @Valid @RequestBody BulkRequest request) {
        List<SubscriptionBulkService.BulkOperation> operations = request.operations().stream()
            .map(operation -> new SubscriptionBulkService.BulkOperation(
                operation.type(),
                operation.feedSourceId(),
                operation.subscriptionId(),
                operation.enabled(),
                operation.displayName()))
            .toList();
        return new BulkResponse(bulkService.execute(session.userId(), operations));
    }

    @GetMapping("/{id}/status")
    @Operation(
        operationId = "getSubscriptionStatus",
        summary = "读取订阅最近状态",
        description = "返回订阅与共享来源信息，以及共享来源当前已入库条目总数。")
    StatusResponse status(
        AuthenticatedSession session,
        @Parameter(description = "订阅主键") @PathVariable UUID id) {
        SubscriptionStatusView status = subscriptionService.status(session.userId(), id);
        return new StatusResponse(status.subscription(), status.entryCount());
    }

    /**
     * 手动刷新当前用户的订阅源：同步执行一次受限轮询并返回结果摘要。
     */
    @PostMapping("/{id}/refresh")
    @Operation(
        operationId = "refreshSubscription",
        summary = "手动刷新订阅源",
        description = "同步执行一次受限轮询并返回结果摘要；不改变订阅设置。")
    RefreshResponse refresh(
        AuthenticatedSession session,
        @Parameter(description = "订阅主键") @PathVariable UUID id) {
        UUID sourceId = subscriptionService.sourceIdForOwned(session.userId(), id);
        PollOutcome outcome = feedPollService.pollSourceNow(sourceId);
        return new RefreshResponse(outcome);
    }

    @Schema(name = "SubscriptionCreateRequest", description = "订阅共享来源请求")
    public record CreateRequest(
        @Schema(description = "要订阅的共享来源主键", format = "uuid") @NotNull UUID feedSourceId,
        @Schema(description = "可选显示名称；缺省使用来源标题", maxLength = 200)
        @Size(max = 200) String displayName) {
    }

    @Schema(name = "SubscriptionUpdateRequest", description = "更新订阅设置请求；未提交字段保持原值")
    public record UpdateRequest(
        @Schema(description = "新的启用状态")
        Boolean enabled,
        @Schema(description = "新的显示名称", maxLength = 200)
        @Size(max = 200) String displayName) {
    }

    @Schema(description = "批量订阅操作请求")
    public record BulkRequest(
        @Schema(description = "按顺序执行的批量操作列表，最多 500 项")
        @NotEmpty @Size(max = 500) List<@Valid BulkOperationRequest> operations) {
    }

    @Schema(description = "单条批量操作；不同操作类型使用不同字段")
    public record BulkOperationRequest(
        @Schema(description = "操作类型：SUBSCRIBE、UNSUBSCRIBE 或 UPDATE", example = "SUBSCRIBE")
        String type,
        @Schema(description = "SUBSCRIBE 操作使用的共享来源主键", format = "uuid")
        UUID feedSourceId,
        @Schema(description = "UNSUBSCRIBE/UPDATE 操作使用的订阅主键", format = "uuid")
        UUID subscriptionId,
        @Schema(description = "UPDATE 操作的新启用状态")
        Boolean enabled,
        @Schema(description = "SUBSCRIBE/UPDATE 操作使用的显示名称", maxLength = 200)
        @Size(max = 200) String displayName) {
    }

    @Schema(description = "当前用户订阅列表响应")
    public record SubscriptionListResponse(
        @Schema(description = "订阅列表") List<SubscriptionView> items) {
    }

    @Schema(description = "订阅创建结果")
    public record CreateResponse(
        @Schema(description = "订阅视图") SubscriptionView subscription,
        @Schema(description = "本次是否新建订阅；false 表示已存在并更新") boolean created) {
    }

    @Schema(description = "订阅更新响应")
    public record SubscriptionResponse(
        @Schema(description = "更新后的订阅视图") SubscriptionView subscription) {
    }

    @Schema(description = "订阅最近状态响应")
    public record StatusResponse(
        @Schema(description = "订阅与共享源信息") SubscriptionView subscription,
        @Schema(description = "共享源当前已入库条目总数") long entryCount) {
    }

    @Schema(description = "批量订阅操作响应")
    public record BulkResponse(
        @Schema(description = "与输入顺序一致的逐项结果") List<SubscriptionBulkService.BulkResult> results) {
    }

    @Schema(description = "手动刷新订阅响应")
    public record RefreshResponse(
        @Schema(description = "本次轮询结果摘要") PollOutcome poll) {
    }
}
