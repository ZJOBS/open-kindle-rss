package com.openkindlerss.epub.application;


/**
 * EPUB 3 生成端口：由快照书稿生成并通过结构校验的 EPUB 产物，不执行网络请求或邮件发送。
 *
 * @author zhangjie
 */
public interface EpubGenerator {

    /**
     * 生成 EPUB 3 产物；失败时抛出携带稳定错误码的 {@link EpubBuildException}。
     *
     * @param book 由不可变批次快照构造的书稿
     */
    EpubArtifact generate(EpubBook book);
}
