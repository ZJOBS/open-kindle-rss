package com.openkindlerss.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 条目列表、搜索与收藏列表的分页和查询限制，对应 {@code application.yaml} 中的 {@code library.*}。
 *
 * <p>默认值为本项目候选配置；所有上限由服务端强制执行，客户端不能覆盖。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "library")
public class LibraryProperties {

    /**
     * 条目与收藏列表的默认分页大小。
     */
    private int pageSizeDefault = 20;

    /**
     * 条目与收藏列表允许的最大分页大小。
     */
    private int pageSizeMax = 100;

    /**
     * 搜索关键词允许的最大字符数。
     */
    private int searchQueryMax = 200;

    /**
     * 过滤规则匹配值允许的最大字符数。
     */
    private int filterValueMax = 500;

    public int getPageSizeDefault() {
        return pageSizeDefault;
    }

    public void setPageSizeDefault(int pageSizeDefault) {
        if (pageSizeDefault <= 0) {
            throw new IllegalArgumentException("library.page-size-default must be positive");
        }
        this.pageSizeDefault = pageSizeDefault;
    }

    public int getPageSizeMax() {
        return pageSizeMax;
    }

    public void setPageSizeMax(int pageSizeMax) {
        if (pageSizeMax <= 0) {
            throw new IllegalArgumentException("library.page-size-max must be positive");
        }
        this.pageSizeMax = pageSizeMax;
    }

    public int getSearchQueryMax() {
        return searchQueryMax;
    }

    public void setSearchQueryMax(int searchQueryMax) {
        if (searchQueryMax <= 0) {
            throw new IllegalArgumentException("library.search-query-max must be positive");
        }
        this.searchQueryMax = searchQueryMax;
    }

    public int getFilterValueMax() {
        return filterValueMax;
    }

    public void setFilterValueMax(int filterValueMax) {
        if (filterValueMax <= 0) {
            throw new IllegalArgumentException("library.filter-value-max must be positive");
        }
        this.filterValueMax = filterValueMax;
    }
}
