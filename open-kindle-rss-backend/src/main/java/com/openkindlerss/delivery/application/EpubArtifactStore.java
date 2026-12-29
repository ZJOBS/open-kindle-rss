package com.openkindlerss.delivery.application;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * 已生成 EPUB artifact 的受控持久化与读取端口。
 *
 * <p>存储位置只保存服务端生成的相对路径，不通过用户 API 暴露；实现必须拒绝绝对路径与路径越界，
 * 并在写入时保证不留下半成品文件。
 *
 * @author zhangjie
 */
public interface EpubArtifactStore {

    /**
     * 原子写入一个批次尝试的 EPUB 字节并返回服务端相对存储位置。
     */
    String store(UUID batchId, byte[] bytes) throws IOException;

    /**
     * 按相对位置读取 artifact；路径非法、缺失、不可读或超过 {@code maxBytes} 时返回空。
     */
    Optional<byte[]> read(String relativeLocation, long maxBytes);

    /**
     * 删除指定相对位置的 artifact；路径非法或删除失败时返回 false。
     */
    boolean delete(String relativeLocation);

    /**
     * 幂等清理 artifact：文件已删除或本来不存在返回 {@code true}；路径非法、符号链接、
     * 非普通文件或 I/O 失败返回 {@code false}。
     */
    boolean deleteIfPresent(String relativeLocation);

    /**
     * 只读校验指定相对位置的 artifact 是否可被安全删除：路径合法且文件不存在，或为受控目录内
     * 的普通文件；路径非法、越界、符号链接或非普通文件返回 {@code false}。不修改文件系统。
     * 供批量删除前预检全部目标，避免部分文件已删除后才发现后续不可删除。
     */
    boolean isDeletable(String relativeLocation);
}
