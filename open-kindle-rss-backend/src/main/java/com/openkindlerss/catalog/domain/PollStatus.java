package com.openkindlerss.catalog.domain;

/**
 * Feed 源轮询状态，对应数据库 {@code app.feed_source.poll_status}。
 * @author zhangjie
 */
public enum PollStatus {
    /**
     * 当前没有轮询任务。
     */
    IDLE,
    /**
     * 正被某个工作进程轮询。
     */
    POLLING,
    /**
     * 上次失败，等待退避后重试。
     */
    RETRY_WAIT
}
