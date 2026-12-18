package com.openkindlerss.subscription.adapter.web;

import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.ingestion.application.FeedPollService;
import com.openkindlerss.ingestion.application.PollOutcome;
import com.openkindlerss.subscription.application.SubscriptionBulkService;
import com.openkindlerss.subscription.application.SubscriptionService;
import com.openkindlerss.subscription.application.SubscriptionStatusView;
import com.openkindlerss.subscription.application.SubscriptionView;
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
    SubscriptionListResponse list(AuthenticatedSession session) {
        return new SubscriptionListResponse(
            subscriptionService.list(session.userId()));
    }

    @PostMapping
    ResponseEntity<CreateResponse> create(
        AuthenticatedSession session, @Valid @RequestBody CreateRequest request) {
        SubscriptionService.CreateResult result = subscriptionService.create(
            session.userId(), request.feedSourceId(), request.displayName());
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(new CreateResponse(result.subscription(), result.created()));
    }

    @PatchMapping("/{id}")
    SubscriptionResponse update(
        AuthenticatedSession session,
        @PathVariable UUID id,
        @Valid @RequestBody UpdateRequest request) {
        return new SubscriptionResponse(subscriptionService.update(
            session.userId(), id, request.enabled(), request.displayName()));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(AuthenticatedSession session, @PathVariable UUID id) {
        subscriptionService.delete(session.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/bulk")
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
    StatusResponse status(AuthenticatedSession session, @PathVariable UUID id) {
        SubscriptionStatusView status = subscriptionService.status(session.userId(), id);
        return new StatusResponse(status.subscription(), status.entryCount());
    }

    /**
     * 手动刷新当前用户的订阅源：同步执行一次受限轮询并返回结果摘要。
     */
    @PostMapping("/{id}/refresh")
    RefreshResponse refresh(AuthenticatedSession session, @PathVariable UUID id) {
        UUID sourceId = subscriptionService.sourceIdForOwned(session.userId(), id);
        PollOutcome outcome = feedPollService.pollSourceNow(sourceId);
        return new RefreshResponse(outcome);
    }

    public record CreateRequest(@NotNull UUID feedSourceId, @Size(max = 200) String displayName) {
    }

    public record UpdateRequest(Boolean enabled, @Size(max = 200) String displayName) {
    }

    public record BulkRequest(
        @NotEmpty @Size(max = 500) List<@Valid BulkOperationRequest> operations) {
    }

    public record BulkOperationRequest(
        String type,
        UUID feedSourceId,
        UUID subscriptionId,
        Boolean enabled,
        @Size(max = 200) String displayName) {
    }

    public record SubscriptionListResponse(List<SubscriptionView> items) {
    }

    public record CreateResponse(SubscriptionView subscription, boolean created) {
    }

    public record SubscriptionResponse(SubscriptionView subscription) {
    }

    public record StatusResponse(SubscriptionView subscription, long entryCount) {
    }

    public record BulkResponse(List<SubscriptionBulkService.BulkResult> results) {
    }

    public record RefreshResponse(PollOutcome poll) {
    }
}
