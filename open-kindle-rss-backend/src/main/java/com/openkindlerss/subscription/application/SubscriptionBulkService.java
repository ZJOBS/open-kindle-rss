package com.openkindlerss.subscription.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.CatalogProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 批量订阅服务：数量受限，每项独立事务并返回逐项结果，允许部分成功。
 *
 * <p>单项失败不会回滚已成功的其他项；错误只返回稳定的错误码和可展示文案。
 *
 * @author zhangjie
 */
@Service
public class SubscriptionBulkService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionBulkService.class);

    private final SubscriptionService subscriptions;
    private final CatalogProperties properties;
    private final TransactionTemplate transactionTemplate;

    public SubscriptionBulkService(
        SubscriptionService subscriptions,
        CatalogProperties properties,
        PlatformTransactionManager transactionManager) {
        this.subscriptions = subscriptions;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 执行批量操作并返回与输入顺序一致的逐项结果。
     */
    public List<BulkResult> execute(UUID userId, List<BulkOperation> operations) {
        if (operations == null || operations.isEmpty()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "EMPTY_BULK_OPERATION",
                "At least one bulk operation is required.",
                false);
        }
        if (operations.size() > properties.getBulkMax()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "BULK_LIMIT_EXCEEDED",
                "At most " + properties.getBulkMax() + " operations are allowed per request.",
                false);
        }

        List<BulkResult> results = new ArrayList<>();
        for (int index = 0; index < operations.size(); index++) {
            int operationIndex = index;
            BulkOperation operation = operations.get(index);
            try {
                BulkResult result = transactionTemplate.execute(
                    status -> apply(userId, operationIndex, operation));
                results.add(result);
            } catch (ApiException exception) {
                results.add(BulkResult.error(
                    operationIndex,
                    exception.getCode(),
                    exception.getMessage(),
                    exception.isRetryable()));
            } catch (RuntimeException exception) {
                log.error(
                    "Bulk subscription operation failed index={} type={}",
                    operationIndex,
                    exception.getClass().getName());
                results.add(BulkResult.error(
                    operationIndex, "INTERNAL_ERROR", "Operation failed.", false));
            }
        }
        return results;
    }

    private BulkResult apply(UUID userId, int index, BulkOperation operation) {
        if (operation == null || operation.type() == null || operation.type().isBlank()) {
            throw invalidOperation("Operation type is required.");
        }
        String type = operation.type().strip().toUpperCase(Locale.ROOT);
        return switch (type) {
            case "SUBSCRIBE" -> {
                if (operation.feedSourceId() == null) {
                    throw invalidOperation("feedSourceId is required for SUBSCRIBE.");
                }
                SubscriptionService.CreateResult created = subscriptions.create(
                    userId, operation.feedSourceId(), operation.displayName());
                yield new BulkResult(
                    index,
                    "OK",
                    created.subscription().id(),
                    created.created(),
                    null,
                    null,
                    false);
            }
            case "UNSUBSCRIBE" -> {
                if (operation.subscriptionId() == null) {
                    throw invalidOperation("subscriptionId is required for UNSUBSCRIBE.");
                }
                subscriptions.delete(userId, operation.subscriptionId());
                yield new BulkResult(
                    index, "OK", operation.subscriptionId(), null, null, null, false);
            }
            case "UPDATE" -> {
                if (operation.subscriptionId() == null) {
                    throw invalidOperation("subscriptionId is required for UPDATE.");
                }
                SubscriptionView updated = subscriptions.update(
                    userId, operation.subscriptionId(), operation.enabled(), operation.displayName());
                yield new BulkResult(index, "OK", updated.id(), null, null, null, false);
            }
            default -> throw invalidOperation("Unsupported operation type.");
        };
    }

    private static ApiException invalidOperation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATION", message, false);
    }

    /**
     * 单条批量操作输入。
     *
     * @param type           SUBSCRIBE、UNSUBSCRIBE 或 UPDATE
     * @param feedSourceId   SUBSCRIBE 使用的共享源 ID
     * @param subscriptionId UNSUBSCRIBE/UPDATE 使用的订阅 ID
     * @param enabled        UPDATE 时的新启用状态，可空
     * @param displayName    订阅/更新时的显示名称，可空
     */
    public record BulkOperation(
        String type,
        UUID feedSourceId,
        UUID subscriptionId,
        Boolean enabled,
        String displayName) {
    }

    /**
     * 单条批量操作结果。
     */
    @Schema(description = "单条批量操作结果")
    public record BulkResult(
        @Schema(description = "对应输入操作的从 0 开始索引") int index,
        @Schema(description = "操作状态：OK 或 ERROR", example = "OK") String status,
        @Schema(description = "成功操作关联的订阅主键，失败时为空", format = "uuid") UUID subscriptionId,
        @Schema(description = "SUBSCRIBE 成功时是否本次新建订阅") Boolean created,
        @Schema(description = "失败时的稳定错误码，成功时为空") String errorCode,
        @Schema(description = "失败时的可展示文案，成功时为空") String message,
        @Schema(description = "失败是否可重试") boolean retryable) {

        static BulkResult error(int index, String code, String message, boolean retryable) {
            return new BulkResult(index, "ERROR", null, null, code, message, retryable);
        }
    }
}
