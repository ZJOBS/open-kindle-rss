package com.openkindlerss.subscription.application;

import com.openkindlerss.catalog.application.FeedSourceInfo;
import com.openkindlerss.catalog.application.FeedSourceStore;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.subscription.domain.Subscription;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 当前用户的订阅管理服务。
 *
 * <p>所有操作都以会话解析出的用户 ID 为边界；查询/更新/删除不存在的订阅或他人订阅时统一返回 404，
 * 避免泄露其他用户的订阅是否存在。
 *
 * @author zhangjie
 */
@Service
public class SubscriptionService {

    private final SubscriptionStore subscriptions;
    private final FeedSourceStore feedSources;
    private final List<SubscriptionDeletionHandler> deletionHandlers;
    private final Clock clock;

    public SubscriptionService(
        SubscriptionStore subscriptions,
        FeedSourceStore feedSources,
        List<SubscriptionDeletionHandler> deletionHandlers,
        Clock clock) {
        this.subscriptions = subscriptions;
        this.feedSources = feedSources;
        this.deletionHandlers = deletionHandlers;
        this.clock = clock;
    }

    /**
     * 列出当前用户全部订阅。
     */
    public List<SubscriptionView> list(UUID userId) {
        List<Subscription> owned = subscriptions.listForUser(userId);
        Map<UUID, FeedSourceInfo> sources = feedSources.findByIds(
            owned.stream().map(Subscription::feedSourceId).toList());
        return owned.stream()
            .filter(subscription -> sources.containsKey(subscription.feedSourceId()))
            .map(subscription -> toView(subscription, sources.get(subscription.feedSourceId())))
            .toList();
    }

    /**
     * 创建订阅；同一用户重复订阅同一源时幂等返回已有订阅。
     */
    public CreateResult create(UUID userId, UUID feedSourceId, String displayName) {
        FeedSourceInfo source = feedSources.findById(feedSourceId)
            .orElseThrow(SubscriptionService::feedSourceNotFound);
        if (!source.isSubscribable()) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "FEED_SOURCE_UNAVAILABLE",
                "Feed source is not available for subscription.",
                false);
        }
        String normalizedDisplayName = normalizeDisplayName(displayName);
        var existing = subscriptions.findByUserAndSource(userId, feedSourceId);
        if (existing.isPresent()) {
            return new CreateResult(toView(existing.get(), source), false);
        }
        try {
            Subscription created = subscriptions.create(new SubscriptionDraft(
                userId, feedSourceId, true, normalizedDisplayName, clock.instant()));
            return new CreateResult(toView(created, source), true);
        } catch (ApiException exception) {
            if ("ALREADY_SUBSCRIBED".equals(exception.getCode())) {
                Subscription raced = subscriptions.findByUserAndSource(userId, feedSourceId)
                    .orElseThrow(() -> exception);
                return new CreateResult(toView(raced, source), false);
            }
            throw exception;
        }
    }

    /**
     * 更新当前用户订阅的启用状态和/或显示名称。
     */
    public SubscriptionView update(
        UUID userId, UUID subscriptionId, Boolean enabled, String displayName) {
        if (enabled == null && displayName == null) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "NO_CHANGES",
                "At least one of enabled or displayName must be provided.",
                false);
        }
        Subscription existing = subscriptions.findOwned(subscriptionId, userId)
            .orElseThrow(SubscriptionService::subscriptionNotFound);
        boolean newEnabled = enabled == null ? existing.enabled() : enabled;
        String newDisplayName = displayName == null
            ? existing.displayName()
            : normalizeDisplayName(displayName);
        Subscription updated = subscriptions.update(
            subscriptionId, userId, newEnabled, newDisplayName, clock.instant());
        FeedSourceInfo source = feedSources.findById(updated.feedSourceId())
            .orElseThrow(SubscriptionService::feedSourceNotFound);
        return toView(updated, source);
    }

    /**
     * 取消当前用户订阅；不删除共享 FeedSource。
     *
     * <p>在同一事务内先通过业务层清理端口删除限定到该订阅的数据（例如订阅级过滤规则），
     * 再删除订阅记录；不依赖数据库外键级联删除，任何清理失败都会回滚整个删除操作。
     */
    @Transactional
    public void delete(UUID userId, UUID subscriptionId) {
        subscriptions.findOwned(subscriptionId, userId)
            .orElseThrow(SubscriptionService::subscriptionNotFound);
        for (SubscriptionDeletionHandler handler : deletionHandlers) {
            handler.deleteScopedData(userId, subscriptionId);
        }
        if (!subscriptions.delete(subscriptionId, userId)) {
            throw subscriptionNotFound();
        }
    }

    /**
     * 返回当前用户订阅对应的共享源 ID；他人订阅统一返回 404。
     */
    public UUID sourceIdForOwned(UUID userId, UUID subscriptionId) {
        return subscriptions.findOwned(subscriptionId, userId)
            .map(Subscription::feedSourceId)
            .orElseThrow(SubscriptionService::subscriptionNotFound);
    }

    /**
     * 返回订阅最近状态和共享源条目数。
     */
    public SubscriptionStatusView status(UUID userId, UUID subscriptionId) {
        Subscription subscription = subscriptions.findOwned(subscriptionId, userId)
            .orElseThrow(SubscriptionService::subscriptionNotFound);
        FeedSourceInfo source = feedSources.findById(subscription.feedSourceId())
            .orElseThrow(SubscriptionService::feedSourceNotFound);
        long entryCount = subscriptions.countEntries(source.id());
        return new SubscriptionStatusView(toView(subscription, source), entryCount);
    }

    static SubscriptionView toView(Subscription subscription, FeedSourceInfo source) {
        return new SubscriptionView(
            subscription.id(),
            subscription.feedSourceId(),
            source.feedUrl(),
            source.siteUrl(),
            source.title(),
            source.description(),
            subscription.enabled(),
            subscription.displayName(),
            subscription.groupId(),
            source.status(),
            source.pollStatus(),
            source.lastPolledAt(),
            source.nextPollAt(),
            source.failureCount(),
            source.lastErrorCode(),
            subscription.createdAt(),
            subscription.updatedAt());
    }

    private static String normalizeDisplayName(String rawDisplayName) {
        if (rawDisplayName == null) {
            return null;
        }
        String trimmed = rawDisplayName.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 200) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_DISPLAY_NAME",
                "Display name must be at most 200 characters.",
                false);
        }
        return trimmed;
    }

    private static ApiException feedSourceNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND, "FEED_SOURCE_NOT_FOUND", "Feed source was not found.", false);
    }

    private static ApiException subscriptionNotFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "SUBSCRIPTION_NOT_FOUND",
            "Subscription was not found.",
            false);
    }

    /**
     * 创建订阅结果。
     *
     * @param subscription 订阅展示模型
     * @param created      是否本次新建
     */
    public record CreateResult(SubscriptionView subscription, boolean created) {
    }
}
