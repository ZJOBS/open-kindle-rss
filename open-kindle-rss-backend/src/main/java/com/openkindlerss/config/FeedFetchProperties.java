package com.openkindlerss.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Feed 发现与抓取配置，对应 {@code application.yaml} 中的 {@code feed-fetch.*}。
 *
 * <p>所有默认值为本项目候选配置，部署方可根据 NAS 网络和站点要求调整。
 * 这些限制是 SSRF 与资源耗尽防护的一部分，生产环境不得关闭。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "feed-fetch")
public class FeedFetchProperties {

    /**
     * 允许的原始 URL 最大长度（字符）。
     */
    private int maxUrlLength = 2048;

    /**
     * 单次响应体解压后的最大字节数。
     */
    private int maxResponseBytes = 2 * 1024 * 1024;

    /**
     * 允许跟随的最大重定向次数；每次重定向都重新校验目标地址。
     */
    private int maxRedirects = 3;

    /**
     * 建立 TCP 连接的超时时间。
     */
    private Duration connectTimeout = Duration.ofSeconds(5);

    /**
     * 等待响应和读取响应体的超时时间。
     */
    private Duration readTimeout = Duration.ofSeconds(10);

    /**
     * HTML 页面中最多尝试的替代 feed 候选数量。
     */
    private int maxAlternateFeeds = 5;

    /**
     * 抓取 Feed 时发送的 User-Agent。
     */
    private String userAgent = "open-kindle-rss/0.1";

    public int getMaxUrlLength() {
        return maxUrlLength;
    }

    public void setMaxUrlLength(int maxUrlLength) {
        this.maxUrlLength = positive("max-url-length", maxUrlLength);
    }

    public int getMaxResponseBytes() {
        return maxResponseBytes;
    }

    public void setMaxResponseBytes(int maxResponseBytes) {
        this.maxResponseBytes = positive("max-response-bytes", maxResponseBytes);
    }

    public int getMaxRedirects() {
        return maxRedirects;
    }

    public void setMaxRedirects(int maxRedirects) {
        if (maxRedirects < 0 || maxRedirects > 10) {
            throw new IllegalArgumentException("feed-fetch.max-redirects must be between 0 and 10");
        }
        this.maxRedirects = maxRedirects;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = boundedTimeout("connect-timeout", connectTimeout);
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = boundedTimeout("read-timeout", readTimeout);
    }

    public int getMaxAlternateFeeds() {
        return maxAlternateFeeds;
    }

    public void setMaxAlternateFeeds(int maxAlternateFeeds) {
        if (maxAlternateFeeds < 0 || maxAlternateFeeds > 20) {
            throw new IllegalArgumentException("feed-fetch.max-alternate-feeds must be between 0 and 20");
        }
        this.maxAlternateFeeds = maxAlternateFeeds;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        if (userAgent == null || userAgent.isBlank() || userAgent.length() > 200) {
            throw new IllegalArgumentException("feed-fetch.user-agent must be non-blank and at most 200 characters");
        }
        this.userAgent = userAgent.strip();
    }

    private static int positive(String name, int value) {
        if (value <= 0) {
            throw new IllegalArgumentException("feed-fetch." + name + " must be positive");
        }
        return value;
    }

    private static Duration boundedTimeout(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("feed-fetch." + name + " must be positive");
        }
        if (value.compareTo(Duration.ofSeconds(1)) < 0 || value.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("feed-fetch." + name + " must be between 1s and 5m");
        }
        return value;
    }
}
