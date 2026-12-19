package com.openkindlerss.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 来源目录与批量订阅的分页/数量限制，对应 {@code application.yaml} 中的 {@code catalog.*}。
 *
 * <p>默认值为本项目候选配置；所有上限由服务端强制执行，客户端不能覆盖。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "catalog")
public class CatalogProperties {

    /**
     * 目录与订阅列表的默认分页大小。
     */
    private int pageSizeDefault = 20;

    /**
     * 目录与订阅列表允许的最大分页大小。
     */
    private int pageSizeMax = 100;

    /**
     * 单次批量订阅操作允许的最大条目数。
     */
    private int bulkMax = 50;

    public int getPageSizeDefault() {
        return pageSizeDefault;
    }

    public void setPageSizeDefault(int pageSizeDefault) {
        if (pageSizeDefault <= 0) {
            throw new IllegalArgumentException("catalog.page-size-default must be positive");
        }
        this.pageSizeDefault = pageSizeDefault;
    }

    public int getPageSizeMax() {
        return pageSizeMax;
    }

    public void setPageSizeMax(int pageSizeMax) {
        if (pageSizeMax <= 0) {
            throw new IllegalArgumentException("catalog.page-size-max must be positive");
        }
        this.pageSizeMax = pageSizeMax;
    }

    public int getBulkMax() {
        return bulkMax;
    }

    public void setBulkMax(int bulkMax) {
        if (bulkMax <= 0 || bulkMax > 500) {
            throw new IllegalArgumentException("catalog.bulk-max must be between 1 and 500");
        }
        this.bulkMax = bulkMax;
    }
}
