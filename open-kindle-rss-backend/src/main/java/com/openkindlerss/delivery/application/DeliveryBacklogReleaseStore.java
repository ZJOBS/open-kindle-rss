package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryBacklogRelease;

import java.util.Optional;
import java.util.UUID;

/**
 * 自动投递跨窗口积压人工释放审计持久化端口。
 *
 * @author zhangjie
 */
public interface DeliveryBacklogReleaseStore {

    /**
     * 追加一条人工释放审计记录。
     */
    void insert(DeliveryBacklogRelease release);

    /**
     * 查询指定用户最近一次人工释放记录；从未释放时返回空。
     */
    Optional<DeliveryBacklogRelease> findLatestByUserId(UUID userId);
}
