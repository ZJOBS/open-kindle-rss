package com.openkindlerss.content.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 按条目批量读取已校验正文图片的只读查询端口，供投递批次创建不可变快照。
 *
 * @author zhangjie
 */
public interface ArticleImageQuery {

    /**
     * 按条目 ID 批量读取图片，返回按条目分组、条目内按原顺序号排序的图片列表。
     *
     * @param entryIds 条目主键集合
     * @return 条目 ID 到图片列表的映射；无图片的条目不出现
     */
    Map<UUID, List<ArticleImage>> findByEntryIds(Collection<UUID> entryIds);
}
