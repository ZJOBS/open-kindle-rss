package com.openkindlerss.catalog.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.FeedFetchProperties;
import java.net.IDN;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Feed URL 的语法规范化与 SSRF 目标校验。
 *
 * <p>语法校验不执行网络请求；{@link #validateForFetch(URI)} 会解析主机并拒绝任何非公网地址。
 * 真正的 HTTP 客户端还会在建立连接时再次通过 {@link HostResolver} 校验，降低 DNS rebinding 风险。
 */
@Component
public class FeedUrlPolicy {

    private static final Set<String> BLOCKED_HOSTS = Set.of(
            "localhost", "metadata.google.internal", "metadata.google.internal.");
    private static final Set<String> BLOCKED_SUFFIXES = Set.of(
            ".localhost", ".local", ".internal", ".home.arpa");

    private final FeedFetchProperties properties;
    private final HostResolver hostResolver;

    public FeedUrlPolicy(FeedFetchProperties properties, HostResolver hostResolver) {
        this.properties = properties;
        this.hostResolver = hostResolver;
    }

    /** 校验并规范化用户输入的 URL；不执行 DNS 解析。 */
    public URI validateInput(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw invalidUrl("Feed URL is required.");
        }
        return normalize(rawUrl.strip());
    }

    /** 校验并规范化重定向目标；额外解析 DNS 并拒绝非公网地址。 */
    public URI validateForFetch(URI uri) {
        URI normalized = normalize(uri.toString());
        ensurePublicHost(normalized);
        return normalized;
    }

    /** 解析并校验主机名；任何解析结果落在非公网范围都会拒绝整个 URL。 */
    public void ensurePublicHost(URI uri) {
        String host = dnsHost(uri);
        List<InetAddress> addresses;
        try {
            addresses = hostResolver.resolve(host);
        } catch (UnknownHostException exception) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "FEED_DNS_FAILED",
                    "Feed host could not be resolved.",
                    false);
        }
        if (addresses == null || addresses.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "FEED_DNS_FAILED",
                    "Feed host could not be resolved.",
                    false);
        }
        for (InetAddress address : addresses) {
            if (!PublicAddressPolicy.isPublic(address)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "FEED_URL_BLOCKED",
                        "Feed URL points to a non-public network address.",
                        false);
            }
        }
    }

    private URI normalize(String rawUrl) {
        if (rawUrl.length() > properties.getMaxUrlLength()) {
            throw invalidUrl("Feed URL is too long.");
        }
        for (int index = 0; index < rawUrl.length(); index++) {
            char character = rawUrl.charAt(index);
            if (Character.isISOControl(character) || Character.isWhitespace(character)) {
                throw invalidUrl("Feed URL contains invalid characters.");
            }
        }

        URI parsed;
        try {
            parsed = new URI(rawUrl);
        } catch (URISyntaxException exception) {
            throw invalidUrl("Feed URL is not a valid URI.");
        }
        if (!parsed.isAbsolute()) {
            throw invalidUrl("Feed URL must be absolute.");
        }
        String scheme = parsed.getScheme() == null
                ? ""
                : parsed.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw invalidUrl("Only HTTP and HTTPS feed URLs are supported.");
        }
        if (parsed.getRawUserInfo() != null) {
            throw invalidUrl("Feed URL must not contain credentials.");
        }

        Authority authority = parseAuthority(parsed);
        String host = authority.host();
        if (host.startsWith("[")) {
            if (!host.endsWith("]") || host.length() <= 2) {
                throw invalidUrl("Feed URL has an invalid IPv6 host.");
            }
        } else {
            if (host.indexOf(':') >= 0) {
                throw invalidUrl("Feed URL has an invalid host.");
            }
            try {
                host = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
            } catch (IllegalArgumentException exception) {
                throw invalidUrl("Feed URL has an invalid host.");
            }
            while (host.endsWith(".") && host.length() > 1) {
                host = host.substring(0, host.length() - 1);
            }
        }
        if (host.isBlank()) {
            throw invalidUrl("Feed URL must include a host.");
        }
        String lowerHost = host.toLowerCase(Locale.ROOT);
        if (BLOCKED_HOSTS.contains(lowerHost)
                || BLOCKED_SUFFIXES.stream().anyMatch(lowerHost::endsWith)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "FEED_URL_BLOCKED",
                    "Feed URL points to a non-public network address.",
                    false);
        }

        int port = authority.port();
        if (port == 0 || port > 65535) {
            throw invalidUrl("Feed URL has an invalid port.");
        }
        if (("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443)) {
            port = -1;
        }

        String rawPath = parsed.getRawPath();
        if (rawPath == null || rawPath.isEmpty()) {
            rawPath = "/";
        }
        String rawQuery = parsed.getRawQuery();
        String normalized = scheme
                + "://"
                + host
                + (port == -1 ? "" : ":" + port)
                + rawPath
                + (rawQuery == null ? "" : "?" + rawQuery);
        try {
            URI result = new URI(normalized).normalize();
            if (result.getHost() == null) {
                throw invalidUrl("Feed URL has an invalid host.");
            }
            return result;
        } catch (URISyntaxException exception) {
            throw invalidUrl("Feed URL is not a valid URI.");
        }
    }

    private static Authority parseAuthority(URI uri) {
        String authority = uri.getRawAuthority();
        if (authority == null || authority.isBlank()) {
            throw invalidUrl("Feed URL must include a host.");
        }
        if (authority.indexOf('@') >= 0) {
            throw invalidUrl("Feed URL must not contain credentials.");
        }
        if (authority.startsWith("[")) {
            int closing = authority.indexOf(']');
            if (closing < 0) {
                throw invalidUrl("Feed URL has an invalid IPv6 host.");
            }
            String host = authority.substring(0, closing + 1);
            String remainder = authority.substring(closing + 1);
            if (remainder.isEmpty()) {
                return new Authority(host, -1);
            }
            if (!remainder.startsWith(":")) {
                throw invalidUrl("Feed URL has an invalid port.");
            }
            return new Authority(host, parsePort(remainder.substring(1)));
        }
        int colon = authority.lastIndexOf(':');
        if (colon < 0) {
            return new Authority(authority, -1);
        }
        if (authority.indexOf(':') != colon) {
            // 未加方括号的 IPv6 字面量。
            throw invalidUrl("Feed URL has an invalid IPv6 host.");
        }
        return new Authority(authority.substring(0, colon), parsePort(authority.substring(colon + 1)));
    }

    private static int parsePort(String rawPort) {
        if (rawPort.isEmpty()) {
            throw invalidUrl("Feed URL has an invalid port.");
        }
        try {
            return Integer.parseInt(rawPort);
        } catch (NumberFormatException exception) {
            throw invalidUrl("Feed URL has an invalid port.");
        }
    }

    private static String dnsHost(URI uri) {
        String host = uri.getHost();
        if (host == null) {
            throw invalidUrl("Feed URL has an invalid host.");
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    private static ApiException invalidUrl(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FEED_URL", message, false);
    }

    private record Authority(String host, int port) {
    }
}
