package com.openkindlerss.operations.application;

/**
 * Quartz 调度器状态读取端口。
 *
 * <p>实现不得返回作业参数、触发器数据、Scheduler 配置或异常细节；查询失败应返回安全降级摘要。
 *
 * @author zhangjie
 */
public interface SchedulerStatusReader {

    /**
     * 读取调度器运行状态与作业/触发器计数摘要。
     */
    SchedulerStatus readStatus();
}
