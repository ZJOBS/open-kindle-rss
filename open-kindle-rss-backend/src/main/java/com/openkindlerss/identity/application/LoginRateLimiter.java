package com.openkindlerss.identity.application;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.openkindlerss.config.RateLimitProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * magic link 登录请求的进程内固定窗口限流器，同时限制来源 IP、邮箱与全局请求量。
 *
 * <p>缓存键只保存来源 IP/邮箱的 SHA-256 哈希，不保留原始值；计数只存在于当前进程，
 * 重启后清空。适用于单实例个人部署，本项目候选实现。
 */
@Component
public class LoginRateLimiter {

    private static final int MAX_TRACKED_KEYS = 10_000;

    private final int perIpLimit;
    private final int perEmailLimit;
    private final int globalLimit;
    private final Duration window;
    private final Clock clock;
    private final Cache<String, Counter> counters;

    public LoginRateLimiter(RateLimitProperties properties, Clock clock) {
        RateLimitProperties.Login login = properties.getLogin();
        this.perIpLimit = requirePositive(login.getPerIp(), "RATE_LIMIT_LOGIN_PER_IP");
        this.perEmailLimit = requirePositive(login.getPerEmail(), "RATE_LIMIT_LOGIN_PER_EMAIL");
        this.globalLimit = requirePositive(login.getGlobal(), "RATE_LIMIT_LOGIN_GLOBAL");
        this.window = requireValidWindow(login.getWindow());
        this.clock = clock;
        this.counters = CacheBuilder.newBuilder()
                .expireAfterWrite(window.toMillis(), TimeUnit.MILLISECONDS)
                .maximumSize(MAX_TRACKED_KEYS)
                .build();
    }

    /**
     * 记录一次登录请求并判断是否超过任一限制。
     *
     * @param remoteAddress 请求来源地址；为空时归入同一空来源键
     * @param email 原始或规范化邮箱；为空时归入同一空邮箱键
     * @return 允许结果，或拒绝时建议的 Retry-After 秒数
     */
    public Decision check(String remoteAddress, String email) {
        Instant now = clock.instant();
        String ipKey = "ip:" + hash(remoteAddress == null ? "" : remoteAddress.strip());
        String emailKey = "email:" + hash(email == null ? "" : email.strip().toLowerCase(Locale.ROOT));

        long retryAfterSeconds = 0;
        retryAfterSeconds = Math.max(retryAfterSeconds, record("global", globalLimit, now));
        retryAfterSeconds = Math.max(retryAfterSeconds, record(ipKey, perIpLimit, now));
        retryAfterSeconds = Math.max(retryAfterSeconds, record(emailKey, perEmailLimit, now));
        return retryAfterSeconds == 0
                ? new Decision(true, 0)
                : new Decision(false, retryAfterSeconds);
    }

    private long record(String key, int limit, Instant now) {
        Counter counter = counterFor(key, now);
        synchronized (counter) {
            Instant windowEnd = counter.windowStart.plus(window);
            if (!now.isBefore(windowEnd)) {
                counter.windowStart = now;
                counter.count = 0;
                windowEnd = now.plus(window);
            }
            if (counter.count < Integer.MAX_VALUE) {
                counter.count++;
            }
            if (counter.count <= limit) {
                return 0;
            }
            long remainingMillis = Duration.between(now, windowEnd).toMillis();
            return Math.max(1, (remainingMillis + 999) / 1000);
        }
    }

    private Counter counterFor(String key, Instant now) {
        Counter existing = counters.getIfPresent(key);
        if (existing != null) {
            return existing;
        }
        Counter created = new Counter(now);
        Counter raced = counters.asMap().putIfAbsent(key, created);
        return raced == null ? created : raced;
    }

    private static String hash(String value) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(OpaqueTokens.sha256(value));
    }

    private static int requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalStateException(name + " must be a positive integer");
        }
        return value;
    }

    private static Duration requireValidWindow(Duration value) {
        if (value == null
                || value.compareTo(Duration.ofSeconds(1)) < 0
                || value.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalStateException(
                    "RATE_LIMIT_LOGIN_WINDOW must be between 1s and 24h");
        }
        return value;
    }

    private static final class Counter {

        private Instant windowStart;
        private int count;

        private Counter(Instant windowStart) {
            this.windowStart = windowStart;
        }
    }

    /**
     * 限流判断结果；{@code retryAfterSeconds} 只在拒绝时大于 0。
     */
    public record Decision(boolean allowed, long retryAfterSeconds) {
    }
}
