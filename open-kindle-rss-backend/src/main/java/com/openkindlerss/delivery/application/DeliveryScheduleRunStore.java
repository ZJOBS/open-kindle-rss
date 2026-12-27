package com.openkindlerss.delivery.application;

import com.openkindlerss.delivery.domain.DeliveryScheduleRun;

/**
 * 自动投递计划窗口处理记录持久化端口。
 *
 * @author zhangjie
 */
public interface DeliveryScheduleRunStore {

    /**
     * 写入一条窗口处理记录；调用方在同一事务内推进计划窗口游标。
     */
    void insert(DeliveryScheduleRun run);
}
