package com.openkindlerss.library.application;

/**
 * 过滤规则预览统计。
 *
 * @param evaluated 评估的条目数
 * @param excluded  被排除的条目数
 * @param included  未被排除的条目数
 * @author zhangjie
 */
public record FilterPreviewSummary(int evaluated, int excluded, int included) {
}
