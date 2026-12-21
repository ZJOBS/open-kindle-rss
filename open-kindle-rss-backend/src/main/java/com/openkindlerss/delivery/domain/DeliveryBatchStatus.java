package com.openkindlerss.delivery.domain;

/**
 * 投递批次状态机，对应 {@code app.delivery_batch.status}。
 *
 * <p>批次创建时登记窗口与不可变条目快照并处于 {@code PLANNED}；领取租约后进入
 * {@code BUILDING} 生成 EPUB，成功进入 {@code READY}，明确失败进入 {@code FAILED}。
 * 阶段 5.2 已实现批次登记/快照、租约领取与条件状态转换；实际 EPUB 生成与投递状态由
 * 后续阶段继续实现。
 *
 * @author zhangjie
 */
public enum DeliveryBatchStatus {

    /** 窗口与不可变条目快照已登记，尚未开始 EPUB 构建。 */
    PLANNED(true),
    /** 已领取构建租约，正在生成 EPUB；可由过期租约恢复。 */
    BUILDING(true),
    /** EPUB 与条目快照已持久记录，尚未投递。 */
    READY(true),
    /** 邮件调用进行中，不允许取消。 */
    SENDING(false),
    /** SMTP 已接受邮件，不允许取消。 */
    SENT(false),
    /** 多收件项场景部分成功，可显式取消。 */
    PARTIAL(true),
    /** 明确失败且可判定未被接受，可显式取消。 */
    FAILED(true),
    /** 请求可能已被接受但结果不确定，需人工核对，不允许取消。 */
    UNCERTAIN(false),
    /** 用户显式取消；不代表已撤回已发邮件。 */
    CANCELLED(true);

    private final boolean cancellable;

    DeliveryBatchStatus(boolean cancellable) {
        this.cancellable = cancellable;
    }

    /**
     * 是否允许通过取消命令转入 {@code CANCELLED}；已处于 {@code CANCELLED} 时由调用方按幂等处理。
     */
    public boolean cancellable() {
        return cancellable;
    }

    /**
     * 判断状态机是否允许迁移到目标状态。
     *
     * <p>同一状态不视为迁移；构建租约被新持有者回收时仍保持 {@code BUILDING}，不经过本方法。
     */
    public boolean canTransitionTo(DeliveryBatchStatus target) {
        if (target == null || target == this) {
            return false;
        }
        return switch (this) {
            case PLANNED -> target == BUILDING || target == CANCELLED;
            case BUILDING -> target == READY || target == FAILED || target == CANCELLED;
            case READY -> target == SENDING || target == FAILED || target == CANCELLED;
            case SENDING -> target == SENT || target == PARTIAL || target == FAILED || target == UNCERTAIN;
            case PARTIAL, FAILED -> target == CANCELLED;
            case SENT, UNCERTAIN, CANCELLED -> false;
        };
    }
}
