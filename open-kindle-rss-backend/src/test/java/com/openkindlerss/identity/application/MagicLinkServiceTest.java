package com.openkindlerss.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.AppProperties;
import com.openkindlerss.config.RateLimitProperties;
import com.openkindlerss.identity.domain.LoginTokenDeliveryStatus;
import com.openkindlerss.identity.domain.UserAccount;
import com.openkindlerss.identity.domain.UserStatus;
import com.openkindlerss.mail.application.MailDeliveryException;
import com.openkindlerss.mail.application.MailMessage;
import com.openkindlerss.mail.application.MailSender;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class MagicLinkServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-17T06:00:00Z");
    private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final FakeUserAccounts users = new FakeUserAccounts();
    private final FakeLoginTokens tokens = new FakeLoginTokens();
    private final FakeMailSender mail = new FakeMailSender();
    private final AppProperties properties = properties(List.of(" Alice@Example.com "));

    @Test
    void allowedEmailCreatesActiveUserStoresHashedTokenAndSendsConfiguredLink() {
        MagicLinkService service = service();

        service.requestMagicLink(" Alice@Example.COM ", "203.0.113.10");

        assertThat(users.createdEmails).containsExactly("Alice@example.com");
        assertThat(users.accounts).containsEntry("Alice@example.com", UserStatus.ACTIVE);
        assertThat(tokens.drafts).hasSize(1);
        LoginTokenDraft draft = tokens.drafts.getFirst();
        assertThat(draft.userId()).isEqualTo(USER_ID);
        assertThat(draft.createdAt()).isEqualTo(NOW);
        assertThat(draft.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(draft.deliveryStatus()).isEqualTo(LoginTokenDeliveryStatus.PENDING);
        assertThat(draft.requestIpHash()).isEqualTo(OpaqueTokens.sha256("203.0.113.10"));
        assertThat(tokens.statusHistory()).containsExactly(
            LoginTokenDeliveryStatus.SENDING,
            LoginTokenDeliveryStatus.ACCEPTED);
        assertThat(mail.messages).hasSize(1);

        MailMessage message = mail.messages.getFirst();
        assertThat(message.from()).isEqualTo("no-reply@example.invalid");
        assertThat(message.to()).isEqualTo("Alice@example.com");
        assertThat(message.subject()).isEqualTo("Sign in to Open Kindle RSS");
        assertThat(message.text())
            .contains("https://reader.example.test/auth/verify?token=")
            .contains("can be used once");

        String rawToken = extractToken(message.text());
        assertThat(rawToken).hasSizeGreaterThanOrEqualTo(40);
        assertThat(draft.tokenHash()).isEqualTo(OpaqueTokens.sha256(rawToken));
        assertThat(new String(draft.tokenHash(), StandardCharsets.UTF_8)).isNotEqualTo(rawToken);
    }

    @Test
    void existingActiveUserReusesAccount() {
        users.seed("Alice@example.com", UserStatus.ACTIVE, USER_ID);
        MagicLinkService service = service();

        service.requestMagicLink("Alice@example.com", "203.0.113.10");

        assertThat(users.createdEmails).isEmpty();
        assertThat(tokens.drafts).hasSize(1);
        assertThat(mail.messages).hasSize(1);
    }

    @Test
    void disallowedInvalidAndBlankEmailsDoNothing() {
        MagicLinkService service = service();

        service.requestMagicLink("mallory@example.com", "203.0.113.10");
        service.requestMagicLink("not-an-email", "203.0.113.10");
        service.requestMagicLink("  ", "203.0.113.10");
        service.requestMagicLink(null, "203.0.113.10");

        assertThat(users.createdEmails).isEmpty();
        assertThat(tokens.drafts).isEmpty();
        assertThat(mail.messages).isEmpty();
    }

    @Test
    void disabledUserReceivesNoTokenOrMail() {
        users.seed("Alice@example.com", UserStatus.DISABLED, USER_ID);
        MagicLinkService service = service();

        service.requestMagicLink("Alice@example.com", "203.0.113.10");

        assertThat(tokens.drafts).isEmpty();
        assertThat(mail.messages).isEmpty();
    }

    @Test
    void mailFailureMarksTokenFailedWithoutThrowingOrLoggingRawToken() {
        mail.failure = new MailDeliveryException("MAIL_SEND_FAILED");
        MagicLinkService service = service();

        service.requestMagicLink("Alice@example.com", "203.0.113.10");

        assertThat(tokens.statusHistory()).containsExactly(
            LoginTokenDeliveryStatus.SENDING,
            LoginTokenDeliveryStatus.FAILED);
        assertThat(users.accounts).containsEntry("Alice@example.com", UserStatus.ACTIVE);
    }

    @Test
    void rateLimitedRequestThrows429WithoutCreatingTokenOrMail() {
        RateLimitProperties rateLimit = new RateLimitProperties();
        rateLimit.getLogin().setPerEmail(1);
        MagicLinkService service = serviceWith(properties, rateLimit);

        service.requestMagicLink("Alice@example.com", "203.0.113.10");
        ApiException exception = catchThrowableOfType(
            () -> service.requestMagicLink("Alice@example.com", "203.0.113.11"),
            ApiException.class);

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(exception.getCode()).isEqualTo("RATE_LIMITED");
        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getRetryAfterSeconds()).isEqualTo(900);
        assertThat(tokens.drafts).hasSize(1);
        assertThat(mail.messages).hasSize(1);
    }

    @Test
    void invalidConfigurationFailsWithoutLeakingConfiguredValues() {
        AppProperties invalidAllowlist = properties(List.of("not-an-email"));
        assertThatThrownBy(() -> serviceWith(invalidAllowlist))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("APP_ALLOWED_LOGIN_EMAILS")
            .hasMessageNotContaining("not-an-email");

        AppProperties invalidBaseUrl = properties(List.of("Alice@example.com"));
        invalidBaseUrl.setPublicBaseUrl("https://user:secret@reader.example.test");
        assertThatThrownBy(() -> serviceWith(invalidBaseUrl))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("APP_PUBLIC_BASE_URL")
            .hasMessageNotContaining("secret");

        AppProperties invalidTtl = properties(List.of("Alice@example.com"));
        invalidTtl.setLoginTokenTtl(Duration.ZERO);
        assertThatThrownBy(() -> serviceWith(invalidTtl))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("APP_LOGIN_TOKEN_TTL");
    }

    private MagicLinkService service() {
        return serviceWith(properties);
    }

    private MagicLinkService serviceWith(AppProperties appProperties) {
        return serviceWith(appProperties, new RateLimitProperties());
    }

    private MagicLinkService serviceWith(
        AppProperties appProperties, RateLimitProperties rateLimitProperties) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new MagicLinkService(
            users,
            tokens,
            mail,
            new LoginRateLimiter(rateLimitProperties, clock),
            appProperties,
            clock);
    }

    private static AppProperties properties(List<String> allowedEmails) {
        AppProperties properties = new AppProperties();
        properties.setPublicBaseUrl("https://reader.example.test/");
        properties.setAllowedLoginEmails(new ArrayList<>(allowedEmails));
        properties.setLoginTokenTtl(Duration.ofMinutes(15));
        properties.setMailFromAddress("no-reply@example.invalid");
        return properties;
    }

    private static String extractToken(String body) {
        String marker = "/auth/verify?token=";
        int start = body.indexOf(marker);
        assertThat(start).isGreaterThanOrEqualTo(0);
        int end = start + marker.length();
        while (end < body.length() && !Character.isWhitespace(body.charAt(end))) {
            end++;
        }
        return body.substring(start + marker.length(), end);
    }

    private static final class FakeUserAccounts implements UserAccountStore {

        private final Map<String, UserAccount> accountsByEmail = new HashMap<>();
        private final List<String> createdEmails = new ArrayList<>();
        private final Map<String, UserStatus> accounts = new HashMap<>();

        void seed(String email, UserStatus status, UUID id) {
            accountsByEmail.put(email, new UserAccount(id, email, status));
            accounts.put(email, status);
        }

        @Override
        public Optional<UserAccount> findByNormalizedEmail(String emailNormalized) {
            return Optional.ofNullable(accountsByEmail.get(emailNormalized));
        }

        @Override
        public Optional<UserAccount> findById(UUID id) {
            return accountsByEmail.values().stream()
                .filter(account -> account.id().equals(id))
                .findFirst();
        }

        @Override
        public UserAccount createActive(String emailNormalized, Instant now) {
            UserAccount account = new UserAccount(USER_ID, emailNormalized, UserStatus.ACTIVE);
            accountsByEmail.put(emailNormalized, account);
            accounts.put(emailNormalized, account.status());
            createdEmails.add(emailNormalized);
            return account;
        }

        @Override
        public boolean lockActiveById(UUID id) {
            return false;
        }

        @Override
        public boolean anonymizeAndDisable(UUID id, String tombstoneEmail, Instant now) {
            return false;
        }
    }

    private static final class FakeLoginTokens implements LoginTokenStore {

        private final List<LoginTokenDraft> drafts = new ArrayList<>();
        private final List<LoginTokenDeliveryStatus> updates = new ArrayList<>();

        @Override
        public UUID create(LoginTokenDraft draft) {
            drafts.add(draft);
            return UUID.randomUUID();
        }

        @Override
        public void updateDeliveryStatus(UUID tokenId, LoginTokenDeliveryStatus status) {
            updates.add(status);
        }

        @Override
        public Optional<LoginTokenSnapshot> findByTokenHash(byte[] tokenHash) {
            return Optional.empty();
        }

        @Override
        public boolean consume(UUID tokenId, Instant now) {
            return false;
        }

        @Override
        public int countExpiredBefore(Instant cutoff) {
            return 0;
        }

        @Override
        public List<UUID> findExpiredIdsBefore(Instant cutoff, int limit) {
            return List.of();
        }

        @Override
        public int deleteExpiredByIds(List<UUID> tokenIds, Instant cutoff) {
            return 0;
        }

        @Override
        public int countByUserId(UUID userId) {
            return 0;
        }

        @Override
        public int deleteByUserId(UUID userId) {
            return 0;
        }

        List<LoginTokenDeliveryStatus> statusHistory() {
            return updates;
        }
    }

    private static final class FakeMailSender implements MailSender {

        private final List<MailMessage> messages = new ArrayList<>();
        private RuntimeException failure;

        @Override
        public void send(MailMessage message) {
            if (failure != null) {
                throw failure;
            }
            messages.add(message);
        }
    }
}
