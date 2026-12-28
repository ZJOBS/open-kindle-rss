package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 清理运行触发方式。
 *
 * @author zhangjie
 */
@Schema(description = "清理运行触发方式：MANUAL 由已认证操作者调用 API 触发；SCHEDULED 由周期 dry-run 作业触发")
public enum CleanupTrigger {

    /** 由已认证操作者通过受保护运维 API 显式触发。 */
    MANUAL,

    /** 由默认关闭的 Quartz 周期作业触发，仅允许 dry-run。 */
    SCHEDULED
}
