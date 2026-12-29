package com.openkindlerss.operations.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.delivery.application.DeliveryPrivacyDeletionStore;
import com.openkindlerss.delivery.application.DeliveryPrivacyDeletionSummary;
import com.openkindlerss.delivery.application.EpubArtifactStore;
import com.openkindlerss.identity.application.LoginTokenStore;
import com.openkindlerss.identity.application.SessionStore;
import com.openkindlerss.identity.application.UserAccountStore;
import com.openkindlerss.library.application.FavoriteStore;
import com.openkindlerss.library.application.FilterRuleStore;
import com.openkindlerss.subscription.application.SubscriptionStore;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 当前登录用户隐私删除应用服务。
 *
 * <p>只允许删除当前会话用户自己的个人数据：先只读预检计数；显式确认后在单一事务内锁定计划与
 * 批次，若存在 {@code BUILDING}/{@code SENDING} 进行中批次或任一受控 EPUB artifact 无法安全删除
 * 则拒绝且不修改数据库；否则按过滤规则→收藏→订阅→订阅分组→投递数据→登录令牌→会话顺序清理，
 * 将 {@code app_user} 转为不可逆匿名停用墓碑（保留用户 UUID 行以维持实例级审计外键），并在同一
 * 事务写入仅含计数的隐私删除审计。共享 FeedSource/FeedEntry/文章正文与其他用户数据保持不变。
 *
 * @author zhangjie
 */
@Service
public class UserPrivacyDeletionService {

    private static final Logger log = LoggerFactory.getLogger(UserPrivacyDeletionService.class);

    private final LoginTokenStore loginTokens;
    private final SessionStore sessions;
    private final UserAccountStore userAccounts;
    private final SubscriptionStore subscriptions;
    private final FilterRuleStore filterRules;
    private final FavoriteStore favorites;
    private final DeliveryPrivacyDeletionStore deliveryPrivacy;
    private final EpubArtifactStore artifacts;
    private final PrivacyDeletionAuditStore auditStore;
    private final Clock clock;

    public UserPrivacyDeletionService(
        LoginTokenStore loginTokens,
        SessionStore sessions,
        UserAccountStore userAccounts,
        SubscriptionStore subscriptions,
        FilterRuleStore filterRules,
        FavoriteStore favorites,
        DeliveryPrivacyDeletionStore deliveryPrivacy,
        EpubArtifactStore artifacts,
        PrivacyDeletionAuditStore auditStore,
        Clock clock) {
        this.loginTokens = loginTokens;
        this.sessions = sessions;
        this.userAccounts = userAccounts;
        this.subscriptions = subscriptions;
        this.filterRules = filterRules;
        this.favorites = favorites;
        this.deliveryPrivacy = deliveryPrivacy;
        this.artifacts = artifacts;
        this.auditStore = auditStore;
        this.clock = clock;
    }

    /**
     * 只读统计当前用户将被删除的个人数据；不删除文件或修改任何状态。
     */
    @Transactional(readOnly = true)
    public PrivacyDeletionPreview previewForUser(UUID userId) {
        Instant observedAt = clock.instant();
        DeliveryPrivacyDeletionSummary delivery = deliveryPrivacy.summarize(userId);
        return new PrivacyDeletionPreview(
            observedAt,
            loginTokens.countByUserId(userId),
            sessions.countByUserId(userId),
            subscriptions.countSubscriptionsByUserId(userId),
            subscriptions.countFeedGroupsByUserId(userId),
            filterRules.countByUserId(userId),
            favorites.countByUserId(userId),
            delivery.plans(),
            delivery.batches(),
            delivery.batchItems(),
            delivery.attempts(),
            delivery.scheduleRuns(),
            delivery.backlogReleases(),
            delivery.resendLinksUnlinked(),
            delivery.artifactCount());
    }

    /**
     * 显式确认后删除当前用户的个人数据并匿名停用账号。
     */
    @Transactional
    public PrivacyDeletionReport deleteForUser(UUID userId, boolean confirmDelete) {
        if (!confirmDelete) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "PRIVACY_DELETION_CONFIRMATION_REQUIRED",
                "删除个人数据必须显式提交 confirmDelete=true");
        }
        Instant now = clock.instant();
        DeliveryPrivacyDeletionSummary delivery = deliveryPrivacy.lockAndSummarize(userId);
        if (delivery.inProgressBatch()) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "PRIVACY_DELETION_IN_PROGRESS",
                "存在构建中或发送中的投递批次，无法删除个人数据");
        }
        // 在投递计划/批次行锁之后锁定用户行，与自动调度（先锁计划再插入批次引用用户）保持同序，
        // 串行化同一用户的并发删除，避免已匿名停用账号被重复删除或触发审计唯一键冲突。
        if (!userAccounts.lockActiveById(userId)) {
            throw new ApiException(
                HttpStatus.UNAUTHORIZED,
                "UNAUTHENTICATED",
                "当前会话用户不存在或已删除");
        }
        // 先只读预检全部受控 artifact 均可安全删除，再开始删除文件与数据库记录；
        // 避免多文件场景下已删除部分文件后才发现后续文件不可删除（如符号链接/越界路径）。
        for (String location : delivery.artifactLocations()) {
            if (!artifacts.isDeletable(location)) {
                throw new ApiException(
                    HttpStatus.CONFLICT,
                    "PRIVACY_DELETION_ARTIFACT_FAILED",
                    "无法安全删除已生成的 EPUB artifact，个人数据未删除");
            }
        }
        for (String location : delivery.artifactLocations()) {
            if (!artifacts.deleteIfPresent(location)) {
                throw new ApiException(
                    HttpStatus.CONFLICT,
                    "PRIVACY_DELETION_ARTIFACT_FAILED",
                    "无法安全删除已生成的 EPUB artifact，个人数据未删除");
            }
        }

        int filterRulesDeleted = filterRules.deleteByUserId(userId);
        int favoritesDeleted = favorites.deleteByUserId(userId);
        int subscriptionsDeleted = subscriptions.deleteSubscriptionsByUserId(userId);
        int feedGroupsDeleted = subscriptions.deleteFeedGroupsByUserId(userId);
        int resendLinksUnlinked = deliveryPrivacy.deleteAllForUser(userId);
        int loginTokensDeleted = loginTokens.deleteByUserId(userId);
        int sessionsDeleted = sessions.deleteByUserId(userId);
        if (!userAccounts.anonymizeAndDisable(userId, tombstoneEmail(userId), now)) {
            throw new ApiException(
                HttpStatus.UNAUTHORIZED,
                "UNAUTHENTICATED",
                "当前会话用户不存在或已删除");
        }

        int deliveryPlans = delivery.plans();
        int deliveryBatches = delivery.batches();
        int deliveryBatchItems = delivery.batchItems();
        int deliveryAttempts = delivery.attempts();
        int deliveryScheduleRuns = delivery.scheduleRuns();
        int deliveryBacklogReleases = delivery.backlogReleases();
        int artifactFiles = delivery.artifactCount();

        auditStore.save(new PrivacyDeletionAuditRecord(
            UUID.randomUUID(),
            userId,
            now,
            loginTokensDeleted,
            sessionsDeleted,
            subscriptionsDeleted,
            feedGroupsDeleted,
            filterRulesDeleted,
            favoritesDeleted,
            deliveryPlans,
            deliveryBatches,
            deliveryBatchItems,
            deliveryAttempts,
            deliveryScheduleRuns,
            deliveryBacklogReleases,
            resendLinksUnlinked,
            artifactFiles));
        log.info(
            "User privacy deletion completed userId={} deletedAt={} loginTokens={} sessions={} "
                + "subscriptions={} feedGroups={} filterRules={} favorites={} deliveryPlans={} "
                + "deliveryBatches={} deliveryBatchItems={} deliveryAttempts={} "
                + "deliveryScheduleRuns={} deliveryBacklogReleases={} "
                + "deliveryResendLinksUnlinked={} artifactFiles={}",
            userId,
            now,
            loginTokensDeleted,
            sessionsDeleted,
            subscriptionsDeleted,
            feedGroupsDeleted,
            filterRulesDeleted,
            favoritesDeleted,
            deliveryPlans,
            deliveryBatches,
            deliveryBatchItems,
            deliveryAttempts,
            deliveryScheduleRuns,
            deliveryBacklogReleases,
            resendLinksUnlinked,
            artifactFiles);
        return new PrivacyDeletionReport(
            now,
            true,
            loginTokensDeleted,
            sessionsDeleted,
            subscriptionsDeleted,
            feedGroupsDeleted,
            filterRulesDeleted,
            favoritesDeleted,
            deliveryPlans,
            deliveryBatches,
            deliveryBatchItems,
            deliveryAttempts,
            deliveryScheduleRuns,
            deliveryBacklogReleases,
            resendLinksUnlinked,
            artifactFiles);
    }

    private static String tombstoneEmail(UUID userId) {
        return "deleted+" + userId + "@deleted.invalid";
    }
}
