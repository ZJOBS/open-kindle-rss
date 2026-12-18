package com.openkindlerss.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.FeedFetchProperties;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import org.junit.jupiter.api.Test;

class FeedUrlPolicyTest {

    private final FeedFetchProperties properties = new FeedFetchProperties();
    private final FeedUrlPolicy policy = new FeedUrlPolicy(
            properties,
            host -> {
                if ("public.example".equals(host)) {
                    return List.of(InetAddress.getByName("93.184.216.34"));
                }
                if ("private.example".equals(host)) {
                    return List.of(InetAddress.getByName("10.0.0.8"));
                }
                if ("mixed.example".equals(host)) {
                    return List.of(
                            InetAddress.getByName("93.184.216.34"),
                            InetAddress.getByName("192.168.1.10"));
                }
                if ("mapped.example".equals(host)) {
                    return List.of(InetAddress.getByName("::ffff:127.0.0.1"));
                }
                if ("ipv6.example".equals(host)) {
                    return List.of(InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946"));
                }
                if (!host.isEmpty() && (Character.isDigit(host.charAt(0)) || host.indexOf(':') >= 0)) {
                    return List.of(InetAddress.getByName(host));
                }
                throw new UnknownHostException(host);
            });

    @Test
    void normalizesSchemeHostDefaultPortPathAndPreservesQuery() {
        assertThat(policy.validateInput("HTTPS://Example.COM:443/Feed?x=1#fragment"))
                .isEqualTo(URI.create("https://example.com/Feed?x=1"));
        assertThat(policy.validateInput("http://example.com"))
                .isEqualTo(URI.create("http://example.com/"));
        assertThat(policy.validateInput("https://example.com/a/../feed?q=%E4%B8%AD"))
                .isEqualTo(URI.create("https://example.com/feed?q=%E4%B8%AD"));
    }

    @Test
    void rejectsUnsafeOrMalformedUrlsWithoutNetworkAccess() {
        assertInvalid("ftp://example.com/feed", "INVALID_FEED_URL");
        assertInvalid("https://user:pass@example.com/feed", "INVALID_FEED_URL");
        assertInvalid("https://example.com/feed\nX-Test: 1", "INVALID_FEED_URL");
        assertInvalid("https:///feed", "INVALID_FEED_URL");
        assertInvalid("https://example.com:0/feed", "INVALID_FEED_URL");
        assertInvalid("https://example.com:99999/feed", "INVALID_FEED_URL");
        assertInvalid("https://localhost/feed", "FEED_URL_BLOCKED");
        assertInvalid("https://service.local/feed", "FEED_URL_BLOCKED");
        assertInvalid("https://metadata.google.internal/feed", "FEED_URL_BLOCKED");
    }

    @Test
    void rejectsTooLongUrl() {
        properties.setMaxUrlLength(64);
        FeedUrlPolicy shortPolicy = new FeedUrlPolicy(properties, host -> List.of());
        assertInvalid(
                shortPolicy,
                "https://example.com/" + "a".repeat(80),
                "INVALID_FEED_URL");
    }

    @Test
    void allowsPublicIpv4AndIpv6Targets() {
        assertThat(policy.validateForFetch(URI.create("https://public.example/feed")))
                .isEqualTo(URI.create("https://public.example/feed"));
        assertThat(policy.validateForFetch(URI.create("https://ipv6.example/feed")))
                .isEqualTo(URI.create("https://ipv6.example/feed"));
    }

    @Test
    void blocksPrivateLoopbackMetadataReservedAndMappedAddresses() {
        assertBlocked(URI.create("http://127.0.0.1/feed"));
        assertBlocked(URI.create("http://10.0.0.1/feed"));
        assertBlocked(URI.create("http://172.16.0.1/feed"));
        assertBlocked(URI.create("http://192.168.1.1/feed"));
        assertBlocked(URI.create("http://169.254.169.254/latest/meta-data/"));
        assertBlocked(URI.create("http://100.64.0.1/feed"));
        assertBlocked(URI.create("http://0.0.0.0/feed"));
        assertBlocked(URI.create("http://[::1]/feed"));
        assertBlocked(URI.create("http://[fc00::1]/feed"));
        assertBlocked(URI.create("http://[fe80::1]/feed"));
        assertBlocked(URI.create("http://[::ffff:127.0.0.1]/feed"));
        assertBlocked(URI.create("https://private.example/feed"));
        assertBlocked(URI.create("https://mixed.example/feed"));
        assertBlocked(URI.create("https://mapped.example/feed"));
    }

    @Test
    void unresolvedHostReturnsDnsFailure() {
        assertThatThrownBy(() -> policy.validateForFetch(URI.create("https://missing.example/feed")))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.getCode()).isEqualTo("FEED_DNS_FAILED");
                    assertThat(api.getStatus().value()).isEqualTo(502);
                    assertThat(api.isRetryable()).isFalse();
                });
    }

    @Test
    void publicAddressPolicyCoversSpecialRanges() throws Exception {
        assertThat(PublicAddressPolicy.isPublic(InetAddress.getByName("93.184.216.34"))).isTrue();
        assertThat(PublicAddressPolicy.isPublic(InetAddress.getByName("198.51.100.10"))).isFalse();
        assertThat(PublicAddressPolicy.isPublic(InetAddress.getByName("203.0.113.10"))).isFalse();
        assertThat(PublicAddressPolicy.isPublic(InetAddress.getByName("198.18.0.1"))).isFalse();
        assertThat(PublicAddressPolicy.isPublic(InetAddress.getByName("224.0.0.1"))).isFalse();
        assertThat(PublicAddressPolicy.isPublic(InetAddress.getByName("2001:db8::1"))).isFalse();
        assertThat(PublicAddressPolicy.isPublic(InetAddress.getByName("ff02::1"))).isFalse();
    }

    private void assertBlocked(URI uri) {
        assertThatThrownBy(() -> policy.validateForFetch(uri))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.getCode()).isEqualTo("FEED_URL_BLOCKED");
                    assertThat(api.getStatus().value()).isEqualTo(400);
                });
    }

    private void assertInvalid(String rawUrl, String code) {
        assertInvalid(policy, rawUrl, code);
    }

    private static void assertInvalid(FeedUrlPolicy target, String rawUrl, String code) {
        assertThatThrownBy(() -> target.validateInput(rawUrl))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.getCode()).isEqualTo(code);
                    assertThat(api.getStatus().value()).isEqualTo(400);
                });
    }
}
