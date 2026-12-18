package com.openkindlerss.ingestion.domain;

/**
 * 单次 Feed 轮询的诊断状态。
 *
 * <p>与数据库 {@code app.poll_run.status} 的 CHECK 约束保持一致。
 *
 * @author zhangjie
 */
public enum PollRunStatus {
    /** 成功解析并处理响应。 */
    SUCCESS,
    /** 服务端返回 304，无内容变化。 */
    NOT_MODIFIED,
    /** 网络、HTTP、解析或内部错误。 */
    FAILED
}
