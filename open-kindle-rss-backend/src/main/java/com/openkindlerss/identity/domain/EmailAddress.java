package com.openkindlerss.identity.domain;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 保守规范化后的邮箱地址：去除首尾空白，仅将域名转为小写。
 * 保留本地部分的点和 {@code +} 标签。
 *
 * @author zhangjie
 */
public record EmailAddress(String value) {

    private static final int MAX_EMAIL_LENGTH = 320;
    private static final int MAX_LOCAL_LENGTH = 64;
    private static final int MAX_DOMAIN_LENGTH = 255;
    private static final Pattern LOCAL_PART = Pattern.compile("[A-Za-z0-9!#$%&'*+/=?^_`{|}~.-]+");
    private static final Pattern DOMAIN = Pattern.compile(
        "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");

    public static Optional<EmailAddress> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_EMAIL_LENGTH) {
            return Optional.empty();
        }

        int at = trimmed.indexOf('@');
        if (at <= 0 || at != trimmed.lastIndexOf('@') || at == trimmed.length() - 1) {
            return Optional.empty();
        }

        String localPart = trimmed.substring(0, at);
        String domain = trimmed.substring(at + 1).toLowerCase(Locale.ROOT);
        if (localPart.length() > MAX_LOCAL_LENGTH
            || domain.length() > MAX_DOMAIN_LENGTH
            || !LOCAL_PART.matcher(localPart).matches()
            || !DOMAIN.matcher(domain).matches()) {
            return Optional.empty();
        }
        return Optional.of(new EmailAddress(localPart + "@" + domain));
    }

    @Override
    public String toString() {
        return "EmailAddress[redacted]";
    }
}
