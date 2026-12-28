package com.openkindlerss.content.application;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 条目正文实例级状态与抓取积压摘要。
 *
 * <p>只包含各正文状态与过期抓取租约计数，不包含正文 HTML、纯文本、标题或错误明细。
 *
 * @param totalContents        正文记录总数
 * @param pending              状态为 PENDING 的正文数量
 * @param fetching             状态为 FETCHING 的正文数量
 * @param ready                状态为 READY 的正文数量
 * @param unavailable          状态为 UNAVAILABLE 的正文数量
 * @param retryWait            状态为 RETRY_WAIT 的正文数量
 * @param staleFetchingLeases  处于 FETCHING 但抓取租约已过期或缺失的正文数量
 * @author zhangjie
 */
@Schema(description = "条目正文各状态与过期抓取租约摘要；仅含计数")
public record ArticleContentStatusSummary(
    @Schema(description = "正文记录总数") int totalContents,
    @Schema(description = "状态为 PENDING 的正文数量") int pending,
    @Schema(description = "状态为 FETCHING 的正文数量") int fetching,
    @Schema(description = "状态为 READY 的正文数量") int ready,
    @Schema(description = "状态为 UNAVAILABLE 的正文数量") int unavailable,
    @Schema(description = "状态为 RETRY_WAIT 的正文数量") int retryWait,
    @Schema(description = "处于 FETCHING 但抓取租约已过期或缺失的正文数量") int staleFetchingLeases) {
}
