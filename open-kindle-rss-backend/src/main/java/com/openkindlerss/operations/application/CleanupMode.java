package com.openkindlerss.operations.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 清理运行模式。
 *
 * @author zhangjie
 */
@Schema(description = "清理运行模式：DRY_RUN 只统计并列出候选；APPLY 在显式确认后执行清理")
public enum CleanupMode {

    /** 只统计并列出将删除/清理的候选对象，不产生任何删除或修改。 */
    DRY_RUN,

    /** 在显式确认后执行清理，并重新校验保护条件。 */
    APPLY
}
