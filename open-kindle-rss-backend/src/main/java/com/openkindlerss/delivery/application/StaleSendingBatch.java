package com.openkindlerss.delivery.application;

import java.util.UUID;

/**
 * 恢复作业扫描到的过期或缺失发送租约候选批次。
 *
 * @param batchId 批次主键
 * @param userId  批次所属用户 ID
 * @author zhangjie
 */
public record StaleSendingBatch(UUID batchId, UUID userId) {
}
