package com.openkindlerss.identity.application;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.AppProperties;
import com.openkindlerss.identity.domain.EmailAddress;
import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;
import com.openkindlerss.identity.domain.UserAccount;
import com.openkindlerss.mail.application.MailMessage;
import com.openkindlerss.mail.application.MailSender;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class MagicLinkService {

    private static final Logger log = LoggerFactory.getLogger(MagicLinkService.class);
    private static final String MAGIC_LINK_SUBJECT = "Sign in to Open Kindle RSS";

    private final UserAccountStore userAccounts;
    private final LoginTokenStore loginTokens;
    private final MailSender mailSender;
    private final LoginRateLimiter rateLimiter;
    private final Clock clock;
    private final Set<String> allowedEmails;
    private final String publicBaseUrl;
    private final String mailFromAddress;
    private final Duration tokenTtl;

    public MagicLinkService(
            UserAccountStore userAccounts,
            LoginTokenStore loginTokens,
            MailSender mailSender,
            LoginRateLimiter rateLimiter,
            AppProperties properties,
            Clock clock) {
        this.userAccounts = userAccounts;
        this.loginTokens = loginTokens;
        this.mailSender = mailSender;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
        this.allowedEmails = parseAllowedEmails(properties.getAllowedLoginEmails());
        this.publicBaseUrl = parsePublicBaseUrl(properties.getPublicBaseUrl());
        this.mailFromAddress = parseMailFromAddress(properties.getMailFromAddress());
        this.tokenTtl = parseTokenTtl(properties.getLoginTokenTtl());
    }

    public void requestMagicLink(String rawEmail, String remoteAddress) {
        Optional<EmailAddress> parsedEmail = EmailAddress.parse(rawEmail);
        // 限流先于允许列表判断，避免通过响应差异推断邮箱是否被允许。
        String emailKey = parsedEmail.map(EmailAddress::value).orElse(rawEmail == null ? "" : rawEmail);
        LoginRateLimiter.Decision decision = rateLimiter.check(remoteAddress, emailKey);
        if (!decision.allowed()) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMITED",
                    "Too many requests",
                    true,
                    decision.retryAfterSeconds());
        }

        if (parsedEmail.isEmpty() || !allowedEmails.contains(parsedEmail.get().value())) {
            return;
        }

        Instant now = clock.instant();
        UserAccount user = userAccounts
                .findByNormalizedEmail(parsedEmail.get().value())
                .orElseGet(() -> userAccounts.createActive(parsedEmail.get().value(), now));
        if (!user.canRequestLogin()) {
            return;
        }

        String rawToken = OpaqueTokens.generate();
        UUID tokenId = loginTokens.create(new LoginTokenDraft(
                user.id(),
                OpaqueTokens.sha256(rawToken),
                now.plus(tokenTtl),
                now,
                hashRemoteAddress(remoteAddress),
                LoginTokenDeliveryStatus.PENDING));
        loginTokens.updateDeliveryStatus(tokenId, LoginTokenDeliveryStatus.SENDING);

        MailMessage message = new MailMessage(
                mailFromAddress,
                user.emailNormalized(),
                MAGIC_LINK_SUBJECT,
                magicLinkBody(buildMagicLink(rawToken)));
        try {
            mailSender.send(message);
            loginTokens.updateDeliveryStatus(tokenId, LoginTokenDeliveryStatus.ACCEPTED);
        } catch (RuntimeException exception) {
            loginTokens.updateDeliveryStatus(tokenId, LoginTokenDeliveryStatus.FAILED);
            log.warn(
                    "Magic link delivery failed tokenId={} type={}",
                    tokenId,
                    exception.getClass().getName());
        }
    }

    private String buildMagicLink(String rawToken) {
        return UriComponentsBuilder.fromUriString(publicBaseUrl)
                .path("/auth/verify")
                .queryParam("token", rawToken)
                .build()
                .encode()
                .toUriString();
    }

    private static String magicLinkBody(String magicLink) {
        return "Sign in to Open Kindle RSS:\n\n"
                + magicLink
                + "\n\nThis link expires soon and can be used once. "
                + "If you did not request it, ignore this email.\n";
    }

    private static byte[] hashRemoteAddress(String remoteAddress) {
        if (remoteAddress == null || remoteAddress.isBlank()) {
            return null;
        }
        return OpaqueTokens.sha256(remoteAddress);
    }

    private static Set<String> parseAllowedEmails(java.util.List<String> configuredEmails) {
        Set<String> allowed = new HashSet<>();
        for (String configuredEmail : configuredEmails) {
            if (configuredEmail == null || configuredEmail.isBlank()) {
                continue;
            }
            EmailAddress address = EmailAddress.parse(configuredEmail)
                    .orElseThrow(() -> new IllegalStateException(
                            "APP_ALLOWED_LOGIN_EMAILS contains an invalid email address"));
            allowed.add(address.value());
        }
        return Set.copyOf(allowed);
    }

    private static String parsePublicBaseUrl(String configuredBaseUrl) {
        if (configuredBaseUrl == null || configuredBaseUrl.isBlank()) {
            throw new IllegalStateException("APP_PUBLIC_BASE_URL must be configured");
        }
        String baseUrl = configuredBaseUrl.strip();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        try {
            URI uri = URI.create(baseUrl);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!("http".equals(scheme) || "https".equals(scheme))
                    || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) {
                throw new IllegalArgumentException("unsupported public base URL");
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "APP_PUBLIC_BASE_URL must be an absolute http(s) URL without credentials, query, or fragment",
                    exception);
        }
        return baseUrl;
    }

    private static String parseMailFromAddress(String configuredFromAddress) {
        return EmailAddress.parse(configuredFromAddress)
                .orElseThrow(() -> new IllegalStateException("SMTP_FROM_ADDRESS must be a valid email address"))
                .value();
    }

    private static Duration parseTokenTtl(Duration configuredTtl) {
        if (configuredTtl == null || configuredTtl.isNegative() || configuredTtl.isZero()) {
            throw new IllegalStateException("APP_LOGIN_TOKEN_TTL must be a positive duration");
        }
        return configuredTtl;
    }
}
