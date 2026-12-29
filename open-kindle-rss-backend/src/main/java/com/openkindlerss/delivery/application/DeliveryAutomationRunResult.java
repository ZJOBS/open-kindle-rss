package com.openkindlerss.delivery.application;

/**
 * 一次自动投递调度运行的摘要结果。
 *
 * <p>不包含收件邮箱、正文、artifact 路径或 SMTP 凭据，只用于日志关联与测试断言。
 *
 * @param initializedSchedules 本次初始化的缺失游标计划数
 * @param processedWindows     本次处理的到期计划窗口数
 * @param batchesCreated       本次新建的自动批次数量
 * @param batchesExisting      命中既有自动批次的数量
 * @param emptyWindows         记录为空窗口并推进游标的数量
 * @param buildAttempts        本次自动构建尝试数量
 * @param autoSendAttempts     本次自动发送尝试数量（仅显式开启自动发送时非零）
 * @param heldBacklogPlans     本次因跨窗口积压超过阈值而新挂起的计划数
 * @param failures             计划窗口/构建/发送阶段被隔离的异常数量
 * @author zhangjie
 */
public record DeliveryAutomationRunResult(
    int initializedSchedules,
    int processedWindows,
    int batchesCreated,
    int batchesExisting,
    int emptyWindows,
    int buildAttempts,
    int autoSendAttempts,
    int heldBacklogPlans,
    int failures) {

    /**
     * 兼容阶段 7.1–7.4 的构造方式，未发生积压挂起时 {@code heldBacklogPlans=0}。
     */
    public DeliveryAutomationRunResult(
        int initializedSchedules,
        int processedWindows,
        int batchesCreated,
        int batchesExisting,
        int emptyWindows,
        int buildAttempts,
        int autoSendAttempts,
        int failures) {
        this(
            initializedSchedules,
            processedWindows,
            batchesCreated,
            batchesExisting,
            emptyWindows,
            buildAttempts,
            autoSendAttempts,
            0,
            failures);
    }

    /**
     * 自动调度关闭或无事可做时的空结果。
     */
    public static DeliveryAutomationRunResult none() {
        return new DeliveryAutomationRunResult(0, 0, 0, 0, 0, 0, 0, 0, 0);
    }
}
