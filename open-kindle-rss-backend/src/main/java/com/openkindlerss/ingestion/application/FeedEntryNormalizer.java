package com.openkindlerss.ingestion.application;

import com.openkindlerss.catalog.application.FeedUrlPolicy;
import com.openkindlerss.catalog.application.ParsedFeedEntry;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * 条目字段规范化与去重键生成。
 *
 * <p>去重顺序：规范化 GUID/Atom ID → 规范化条目 URL → 来源 ID + 规范化标题 + 发布时间哈希。
 * 所有键都带 {@code v1:} 版本前缀，避免未来算法变化造成静默碰撞。
 *
 * @author zhangjie
 */
@Component
public class FeedEntryNormalizer {

    /** 当前去重算法版本。 */
    public static final String DEDUPE_VERSION = "v1";

    private static final int MAX_EXTERNAL_ID_LENGTH = 2048;
    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_TITLE_LENGTH = 1000;
    private static final int MAX_AUTHOR_LENGTH = 500;
    private static final int MAX_SUMMARY_LENGTH = 10000;

    private final FeedUrlPolicy urlPolicy;

    public FeedEntryNormalizer(FeedUrlPolicy urlPolicy) {
        this.urlPolicy = urlPolicy;
    }

    /**
     * 将解析到的原始条目规范化；三个身份字段（GUID、URL、标题）都缺失时返回空。
     */
    public Optional<FeedEntryDraft> normalize(UUID sourceId, URI baseUri, ParsedFeedEntry raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String externalId = trimToNull(raw.externalId(), MAX_EXTERNAL_ID_LENGTH);
        String canonicalUrl = normalizeEntryUrl(baseUri, raw.canonicalUrl());
        String title = trimToNull(raw.title(), MAX_TITLE_LENGTH);
        if (title == null) {
            title = canonicalUrl != null ? canonicalUrl : externalId;
        }
        if (externalId == null && canonicalUrl == null && title == null) {
            return Optional.empty();
        }
        String dedupeKey = dedupeKey(sourceId, externalId, canonicalUrl, title, raw.publishedAt());
        return Optional.of(new FeedEntryDraft(
            dedupeKey,
            externalId,
            canonicalUrl,
            title,
            trimToNull(raw.author(), MAX_AUTHOR_LENGTH),
            trimToNull(raw.summary(), MAX_SUMMARY_LENGTH),
            raw.publishedAt(),
            raw.updatedAt()));
    }

    /**
     * 生成稳定的带版本去重键。
     */
    public static String dedupeKey(
        UUID sourceId,
        String externalId,
        String canonicalUrl,
        String title,
        Instant publishedAt) {
        if (externalId != null) {
            return DEDUPE_VERSION + ":guid:" + sha256Hex(externalId);
        }
        if (canonicalUrl != null) {
            return DEDUPE_VERSION + ":url:" + sha256Hex(canonicalUrl);
        }
        String titleKey = title == null
            ? ""
            : title.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        String material = sourceId + "\n" + titleKey + "\n"
            + (publishedAt == null ? "" : publishedAt.toString());
        return DEDUPE_VERSION + ":fallback:" + sha256Hex(material);
    }

    private String normalizeEntryUrl(URI baseUri, String rawUrl) {
        String trimmed = trimToNull(rawUrl, MAX_URL_LENGTH * 4);
        if (trimmed == null) {
            return null;
        }
        try {
            URI resolved = baseUri == null ? new URI(trimmed) : baseUri.resolve(trimmed);
            URI normalized = urlPolicy.validateInput(resolved.toString());
            if (normalized.toString().length() > MAX_URL_LENGTH) {
                return null;
            }
            return normalized.toString();
        } catch (Exception exception) {
            // 非法或显式被阻止主机名的链接不进入 canonical_url，可使用 GUID 或退回去重键；
            // 其余地址在后续正文抓取前由 SSRF 策略重新校验。
            return null;
        }
    }

    private static String trimToNull(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
