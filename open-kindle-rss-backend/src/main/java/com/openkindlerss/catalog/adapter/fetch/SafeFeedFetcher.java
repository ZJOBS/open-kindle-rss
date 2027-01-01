package com.openkindlerss.catalog.adapter.fetch;

import com.openkindlerss.catalog.application.FeedFetcher;
import com.openkindlerss.catalog.application.FeedUrlPolicy;
import com.openkindlerss.catalog.application.FetchedDocument;
import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.FeedFetchProperties;
import jakarta.annotation.PreDestroy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import javax.net.ssl.SSLException;

import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 受限 HTTP 抓取器：手动跟随重定向、每次校验目标地址、限制超时与响应体大小，并启用 HTTPS 证书校验。
 *
 * <p>Apache HttpClient 在建立连接时会调用 {@link ValidatingDnsResolver}，使实际连接的地址
 * 再次通过公网地址策略，降低 DNS rebinding 风险。
 *
 * @author zhangjie
 */
@Component
public class SafeFeedFetcher implements FeedFetcher {

    private final FeedFetchProperties properties;
    private final FeedUrlPolicy urlPolicy;
    private final CloseableHttpClient httpClient;
    private final ResponseExecutor responseExecutor;

    /**
     * 生产构造器：创建启用连接时 DNS 校验的受限 HTTP 客户端。
     */
    @Autowired
    public SafeFeedFetcher(
        FeedFetchProperties properties, FeedUrlPolicy urlPolicy, SystemHostResolver hostResolver) {
        this.properties = properties;
        this.urlPolicy = urlPolicy;
        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
            .setDnsResolver(new ValidatingDnsResolver(hostResolver))
            .setDefaultConnectionConfig(connectionConfig(properties))
            .setMaxConnTotal(20)
            .setMaxConnPerRoute(5)
            .build();
        this.httpClient = HttpClients.custom()
            .setConnectionManager(connectionManager)
            .disableRedirectHandling()
            .disableAutomaticRetries()
            .disableCookieManagement()
            .setDefaultRequestConfig(requestConfig(properties))
            .build();
        this.responseExecutor = new ResponseExecutor() {
            @Override
            public RawResponse execute(URI uri) throws IOException {
                return executeWithClient(uri, null, null);
            }

            @Override
            public RawResponse execute(URI uri, String etag, String lastModified) throws IOException {
                return executeWithClient(uri, etag, lastModified);
            }
        };
    }

    /**
     * 测试构造器：注入响应执行器，便于在不访问网络的情况下验证重定向与校验逻辑。
     */
    SafeFeedFetcher(
        FeedFetchProperties properties, FeedUrlPolicy urlPolicy, ResponseExecutor responseExecutor) {
        this.properties = properties;
        this.urlPolicy = urlPolicy;
        this.httpClient = null;
        this.responseExecutor = responseExecutor;
    }

    @PreDestroy
    void close() {
        if (httpClient == null) {
            return;
        }
        try {
            httpClient.close();
        } catch (IOException exception) {
            // 关闭失败不影响应用退出。
        }
    }

    @Override
    public FetchedDocument fetch(URI uri) {
        return fetch(uri, null, null);
    }

    @Override
    public FetchedDocument fetch(URI uri, String etag, String lastModified) {
        URI current = urlPolicy.validateForFetch(uri);
        String requestEtag = blankToNull(etag);
        String requestLastModified = blankToNull(lastModified);
        for (int redirectCount = 0; redirectCount <= properties.getMaxRedirects(); redirectCount++) {
            RawResponse response;
            try {
                response = responseExecutor.execute(current, requestEtag, requestLastModified);
            } catch (IOException exception) {
                throw mapIOException(exception);
            }
            if (response.statusCode() == 304) {
                return new FetchedDocument(
                    current,
                    response.contentType(),
                    new byte[0],
                    response.statusCode(),
                    response.etag() == null ? requestEtag : response.etag(),
                    response.lastModified() == null ? requestLastModified : response.lastModified(),
                    true);
            }
            if (isRedirect(response.statusCode())) {
                if (redirectCount == properties.getMaxRedirects()) {
                    throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "FEED_REDIRECT_LIMIT",
                        "Feed URL redirected too many times.",
                        false);
                }
                URI target = resolveRedirect(current, response.location());
                URI validated = urlPolicy.validateForFetch(target);
                if ("https".equalsIgnoreCase(current.getScheme())
                    && "http".equalsIgnoreCase(validated.getScheme())) {
                    throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "FEED_URL_BLOCKED",
                        "Feed redirect downgraded HTTPS to HTTP.",
                        false);
                }
                current = validated;
                continue;
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                boolean retryable =
                    response.statusCode() >= 500 || response.statusCode() == 429;
                throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "FEED_HTTP_ERROR",
                    "Feed server returned HTTP " + response.statusCode() + ".",
                    retryable);
            }
            return new FetchedDocument(
                current,
                response.contentType(),
                response.body(),
                response.statusCode(),
                response.etag(),
                response.lastModified(),
                false);
        }
        // 循环条件保证不会到达此处。
        throw new IllegalStateException("Redirect loop terminated unexpectedly");
    }

    private RawResponse executeWithClient(URI uri, String etag, String lastModified) throws IOException {
        HttpGet request = new HttpGet(uri);
        request.setHeader(HttpHeaders.USER_AGENT, properties.getUserAgent());
        request.setHeader(
            HttpHeaders.ACCEPT,
            "application/rss+xml, application/atom+xml, application/rdf+xml, "
                + "application/xml, text/xml, text/html;q=0.8, */*;q=0.1");
        request.setHeader(HttpHeaders.ACCEPT_ENCODING, "gzip, deflate");
        if (etag != null) {
            request.setHeader(HttpHeaders.IF_NONE_MATCH, etag);
        }
        if (lastModified != null) {
            request.setHeader(HttpHeaders.IF_MODIFIED_SINCE, lastModified);
        }
        return httpClient.execute(request, response -> {
            int status = response.getCode();
            String location = response.getFirstHeader(HttpHeaders.LOCATION) == null
                ? null
                : response.getFirstHeader(HttpHeaders.LOCATION).getValue();
            String responseEtag = headerValue(response, HttpHeaders.ETAG);
            String responseLastModified = headerValue(response, HttpHeaders.LAST_MODIFIED);
            String contentType = null;
            HttpEntity entity = response.getEntity();
            if (entity != null && entity.getContentType() != null) {
                // 保留 charset 参数，避免 text/xml 等响应按 US-ASCII 解码导致非 ASCII 内容损坏。
                contentType = normalizeResponseContentType(entity.getContentType());
            }
            byte[] body = new byte[0];
            if (status >= 200 && status < 300) {
                body = readLimited(entity);
            }
            return new RawResponse(
                status, location, contentType, body, responseEtag, responseLastModified);
        });
    }

    private static String headerValue(org.apache.hc.core5.http.HttpResponse response, String name) {
        org.apache.hc.core5.http.Header header = response.getFirstHeader(name);
        return header == null ? null : blankToNull(header.getValue());
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static String normalizeResponseContentType(String rawContentType) {
        // ContentType 规范化输出会保留 charset 等参数，供 Rome XmlReader 正确识别编码。
        return ContentType.parse(rawContentType).toString();
    }

    private ApiException mapIOException(IOException exception) {
        if (exception instanceof UnknownHostException unknownHostException) {
            if (hasCause(unknownHostException, BlockedAddressException.class)) {
                return blockedAddress();
            }
            return new ApiException(
                HttpStatus.BAD_GATEWAY,
                "FEED_DNS_FAILED",
                "Feed host could not be resolved.",
                false);
        }
        if (exception instanceof ConnectTimeoutException || exception instanceof SocketTimeoutException) {
            return timeout();
        }
        if (exception instanceof SSLException) {
            return new ApiException(
                HttpStatus.BAD_GATEWAY,
                "FEED_TLS_FAILED",
                "Feed server TLS handshake failed.",
                false);
        }
        if (hasCause(exception, BlockedAddressException.class)) {
            return blockedAddress();
        }
        if (hasCause(exception, SocketTimeoutException.class)
            || hasCause(exception, ConnectTimeoutException.class)) {
            return timeout();
        }
        if (hasCause(exception, SSLException.class)) {
            return new ApiException(
                HttpStatus.BAD_GATEWAY,
                "FEED_TLS_FAILED",
                "Feed server TLS handshake failed.",
                false);
        }
        return new ApiException(
            HttpStatus.BAD_GATEWAY,
            "FEED_FETCH_FAILED",
            "Feed server could not be reached.",
            true);
    }

    byte[] readLimited(HttpEntity entity) throws IOException {
        if (entity == null) {
            return new byte[0];
        }
        long declaredLength = entity.getContentLength();
        if (declaredLength > properties.getMaxResponseBytes()) {
            throw tooLarge();
        }
        try (InputStream input = entity.getContent()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > properties.getMaxResponseBytes()) {
                    throw tooLarge();
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static URI resolveRedirect(URI current, String location) {
        if (location == null || location.isBlank()) {
            throw new ApiException(
                HttpStatus.BAD_GATEWAY,
                "FEED_REDIRECT_INVALID",
                "Feed server returned an invalid redirect.",
                false);
        }
        try {
            return current.resolve(new URI(location.strip()));
        } catch (URISyntaxException | IllegalArgumentException exception) {
            throw new ApiException(
                HttpStatus.BAD_GATEWAY,
                "FEED_REDIRECT_INVALID",
                "Feed server returned an invalid redirect.",
                false);
        }
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static ApiException blockedAddress() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "FEED_URL_BLOCKED",
            "Feed URL points to a non-public network address.",
            false);
    }

    private static ApiException timeout() {
        return new ApiException(
            HttpStatus.GATEWAY_TIMEOUT,
            "FEED_TIMEOUT",
            "Feed request timed out.",
            true);
    }

    private static ApiException tooLarge() {
        return new ApiException(
            HttpStatus.UNPROCESSABLE_ENTITY,
            "FEED_TOO_LARGE",
            "Feed response exceeds the maximum allowed size.",
            false);
    }

    private static RequestConfig requestConfig(FeedFetchProperties properties) {
        Timeout connect = Timeout.ofMilliseconds(properties.getConnectTimeout().toMillis());
        Timeout read = Timeout.ofMilliseconds(properties.getReadTimeout().toMillis());
        return RequestConfig.custom()
            .setConnectionRequestTimeout(connect)
            .setConnectTimeout(connect)
            .setResponseTimeout(read)
            .build();
    }

    private static ConnectionConfig connectionConfig(FeedFetchProperties properties) {
        Timeout connect = Timeout.ofMilliseconds(properties.getConnectTimeout().toMillis());
        Timeout read = Timeout.ofMilliseconds(properties.getReadTimeout().toMillis());
        return ConnectionConfig.custom()
            .setConnectTimeout(connect)
            .setSocketTimeout(read)
            .build();
    }

    /**
     * 响应执行器抽象，便于测试重定向与 SSRF 校验，不影响生产 HTTP 客户端行为。
     */
    @FunctionalInterface
    interface ResponseExecutor {
        RawResponse execute(URI uri) throws IOException;

        /**
         * 默认忽略条件请求头，兼容只验证重定向/SSRF 的旧测试替身。
         */
        default RawResponse execute(URI uri, String etag, String lastModified) throws IOException {
            return execute(uri);
        }
    }

    /**
     * 单次 HTTP 响应的最小字段集合。
     */
    record RawResponse(
        int statusCode,
        String location,
        String contentType,
        byte[] body,
        String etag,
        String lastModified) {

        /**
         * 兼容不关心 validators 的旧测试替身。
         */
        RawResponse(int statusCode, String location, String contentType, byte[] body) {
            this(statusCode, location, contentType, body, null, null);
        }
    }
}
