package com.openkindlerss.delivery.application;

import java.time.Instant;
import java.util.List;

/**
 * 受控应用临时文件清理端口。
 *
 * <p>仅识别服务端实际创建的临时文件命名模式与受控目录：EPUB artifact 批次目录下的
 * {@code .tmp-*.epub}，以及实例标记文件同目录下的 {@code instance-token-*.tmp}。
 * dry-run 只读统计与列出候选；删除必须重新校验位置、普通文件、非符号链接与修改时间截止线，
 * 不跟随符号链接、不递归、不触碰其他文件。
 *
 * @author zhangjie
 */
public interface TempFileCleanupStore {

    /**
     * 统计修改时间早于截止时间的受控临时文件数量；不修改文件系统。
     */
    int countStaleTemporaryFiles(Instant cutoff);

    /**
     * 按修改时间升序返回最多 {@code limit} 个早于截止时间的受控临时文件候选；不修改文件系统。
     */
    List<TempFileCleanupCandidate> findStaleTemporaryFiles(Instant cutoff, int limit);

    /**
     * 重新校验候选仍属于受控位置、为普通文件且修改时间早于截止时间后删除；
     * 文件已不存在视为成功，非法位置、符号链接、非普通文件或 I/O 失败返回 false。
     */
    boolean deleteStaleTemporaryFile(TempFileCleanupCandidate candidate, Instant cutoff);
}
