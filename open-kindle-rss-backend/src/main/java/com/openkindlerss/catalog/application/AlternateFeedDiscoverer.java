package com.openkindlerss.catalog.application;

import java.net.URI;
import java.util.List;

/**
 * 从 HTML 页面中发现候选 Feed 地址。实现只做解析和绝对化，不执行网络请求。
 * @author zhangjie
 */
public interface AlternateFeedDiscoverer {

    /**
     * 返回页面中声明的候选 Feed 地址，已去重并限制数量。
     */
    List<URI> discover(URI pageUri, byte[] body);
}
