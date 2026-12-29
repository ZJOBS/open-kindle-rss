package com.openkindlerss.subscription.adapter.persistence;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.subscription.application.SubscriptionDraft;
import com.openkindlerss.subscription.application.SubscriptionStore;
import com.openkindlerss.subscription.domain.Subscription;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 订阅持久化适配器。
 *
 * <p>订阅读写通过 JPA 实体完成；条目计数直接查询 {@code app.feed_entry}，
 * 仅用于状态页统计，不修改 ingestion 数据。
 *
 * @author zhangjie
 */
@Component
public class JpaSubscriptionStore implements SubscriptionStore {

    private final SubscriptionRepository repository;
    private final JdbcTemplate jdbcTemplate;

    public JpaSubscriptionStore(SubscriptionRepository repository, JdbcTemplate jdbcTemplate) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<Subscription> listForUser(UUID userId) {
        return repository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
            .map(JpaSubscriptionStore::toDomain)
            .toList();
    }

    @Override
    public Optional<Subscription> findOwned(UUID id, UUID userId) {
        return repository.findByIdAndUserId(id, userId).map(JpaSubscriptionStore::toDomain);
    }

    @Override
    public Optional<Subscription> findByUserAndSource(UUID userId, UUID feedSourceId) {
        return repository.findByUserIdAndFeedSourceId(userId, feedSourceId)
            .map(JpaSubscriptionStore::toDomain);
    }

    @Override
    public Subscription create(SubscriptionDraft draft) {
        SubscriptionEntity entity = new SubscriptionEntity();
        entity.setUserId(draft.userId());
        entity.setFeedSourceId(draft.feedSourceId());
        entity.setEnabled(draft.enabled());
        entity.setDisplayName(draft.displayName());
        entity.setCreatedAt(draft.now());
        entity.setUpdatedAt(draft.now());
        try {
            return toDomain(repository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException exception) {
            // 并发创建同一订阅时由唯一约束兜底；回读确认确实已存在后再返回冲突。
            if (repository.findByUserIdAndFeedSourceId(draft.userId(), draft.feedSourceId()).isPresent()) {
                throw new ApiException(
                    HttpStatus.CONFLICT,
                    "ALREADY_SUBSCRIBED",
                    "The feed source is already subscribed.",
                    false);
            }
            throw exception;
        }
    }

    @Override
    public Subscription update(
        UUID id, UUID userId, boolean enabled, String displayName, Instant now) {
        SubscriptionEntity entity = repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND,
                "SUBSCRIPTION_NOT_FOUND",
                "Subscription was not found.",
                false));
        entity.setEnabled(enabled);
        entity.setDisplayName(displayName);
        entity.setUpdatedAt(now);
        return toDomain(repository.saveAndFlush(entity));
    }

    @Override
    public boolean delete(UUID id, UUID userId) {
        return repository.deleteOwned(id, userId) == 1;
    }

    @Override
    public long countEntries(UUID feedSourceId) {
        Long count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.feed_entry WHERE feed_source_id = ?",
            Long.class,
            feedSourceId);
        return count == null ? 0 : count;
    }

    @Override
    public int countSubscriptionsByUserId(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.subscription WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    @Override
    public int deleteSubscriptionsByUserId(UUID userId) {
        return jdbcTemplate.update("DELETE FROM app.subscription WHERE user_id = ?", userId);
    }

    @Override
    public int countFeedGroupsByUserId(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM app.user_feed_group WHERE user_id = ?",
            Integer.class,
            userId);
        return count == null ? 0 : count;
    }

    @Override
    public int deleteFeedGroupsByUserId(UUID userId) {
        return jdbcTemplate.update("DELETE FROM app.user_feed_group WHERE user_id = ?", userId);
    }

    private static Subscription toDomain(SubscriptionEntity entity) {
        return new Subscription(
            entity.getId(),
            entity.getUserId(),
            entity.getFeedSourceId(),
            entity.isEnabled(),
            entity.getDisplayName(),
            entity.getGroupId(),
            entity.getCreatedAt(),
            entity.getUpdatedAt());
    }
}
