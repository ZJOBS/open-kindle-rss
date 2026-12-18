package com.openkindlerss.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.config.RateLimitProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginRateLimiterTest {

    private static final Instant START = Instant.parse("2026-12-18T00:00:00Z");

    @Test
    void emailLimitRejectsAcrossIpsAndResetsAfterWindow() {
        RateLimitProperties properties = properties();
        properties.getLogin().setPerEmail(2);
        properties.getLogin().setPerIp(100);
        properties.getLogin().setGlobal(100);
        properties.getLogin().setWindow(Duration.ofMinutes(10));
        MutableClock clock = new MutableClock(START);
        LoginRateLimiter limiter = new LoginRateLimiter(properties, clock);

        assertThat(limiter.check("203.0.113.1", "alice@example.com").allowed()).isTrue();
        assertThat(limiter.check("203.0.113.2", "alice@example.com").allowed()).isTrue();
        LoginRateLimiter.Decision rejected =
                limiter.check("203.0.113.3", "alice@example.com");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfterSeconds()).isEqualTo(600);

        clock.advance(Duration.ofMinutes(10));
        assertThat(limiter.check("203.0.113.3", "alice@example.com").allowed()).isTrue();
    }

    @Test
    void ipLimitRejectsAcrossDifferentEmails() {
        RateLimitProperties properties = properties();
        properties.getLogin().setPerIp(2);
        properties.getLogin().setPerEmail(100);
        properties.getLogin().setGlobal(100);
        LoginRateLimiter limiter = new LoginRateLimiter(properties, new MutableClock(START));

        assertThat(limiter.check("203.0.113.10", "alice@example.com").allowed()).isTrue();
        assertThat(limiter.check("203.0.113.10", "bob@example.com").allowed()).isTrue();
        assertThat(limiter.check("203.0.113.10", "carol@example.com").allowed()).isFalse();

        assertThat(limiter.check("203.0.113.11", "carol@example.com").allowed()).isTrue();
    }

    @Test
    void globalLimitRejectsAcrossDifferentIpsAndEmails() {
        RateLimitProperties properties = properties();
        properties.getLogin().setPerIp(100);
        properties.getLogin().setPerEmail(100);
        properties.getLogin().setGlobal(2);
        LoginRateLimiter limiter = new LoginRateLimiter(properties, new MutableClock(START));

        assertThat(limiter.check("203.0.113.20", "alice@example.com").allowed()).isTrue();
        assertThat(limiter.check("203.0.113.21", "bob@example.com").allowed()).isTrue();
        LoginRateLimiter.Decision rejected =
                limiter.check("203.0.113.22", "carol@example.com");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfterSeconds()).isPositive();
    }

    @Test
    void retryAfterRoundsPartialSecondsUp() {
        RateLimitProperties properties = properties();
        properties.getLogin().setPerEmail(1);
        properties.getLogin().setPerIp(100);
        properties.getLogin().setGlobal(100);
        properties.getLogin().setWindow(Duration.ofSeconds(10));
        MutableClock clock = new MutableClock(START);
        LoginRateLimiter limiter = new LoginRateLimiter(properties, clock);

        assertThat(limiter.check("203.0.113.30", "alice@example.com").allowed()).isTrue();
        clock.advance(Duration.ofMillis(1500));

        LoginRateLimiter.Decision rejected =
                limiter.check("203.0.113.31", "alice@example.com");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfterSeconds()).isEqualTo(9);
    }

    @Test
    void blankSourceAndEmailUseTheirOwnBuckets() {
        RateLimitProperties properties = properties();
        properties.getLogin().setPerEmail(1);
        LoginRateLimiter limiter = new LoginRateLimiter(properties, new MutableClock(START));

        assertThat(limiter.check(null, null).allowed()).isTrue();
        assertThat(limiter.check(" ", " ").allowed()).isFalse();
    }

    @Test
    void invalidConfigurationFailsWithoutLeakingValues() {
        assertInvalid(properties -> properties.getLogin().setPerIp(0), "RATE_LIMIT_LOGIN_PER_IP");
        assertInvalid(properties -> properties.getLogin().setPerEmail(-1), "RATE_LIMIT_LOGIN_PER_EMAIL");
        assertInvalid(properties -> properties.getLogin().setGlobal(0), "RATE_LIMIT_LOGIN_GLOBAL");
        assertInvalid(properties -> properties.getLogin().setWindow(null), "RATE_LIMIT_LOGIN_WINDOW");
        assertInvalid(
                properties -> properties.getLogin().setWindow(Duration.ZERO),
                "RATE_LIMIT_LOGIN_WINDOW");
        assertInvalid(
                properties -> properties.getLogin().setWindow(Duration.ofMillis(500)),
                "RATE_LIMIT_LOGIN_WINDOW");
        assertInvalid(
                properties -> properties.getLogin().setWindow(Duration.ofHours(25)),
                "RATE_LIMIT_LOGIN_WINDOW");
    }

    @Test
    void defaultConfigurationIsValid() {
        LoginRateLimiter limiter =
                new LoginRateLimiter(new RateLimitProperties(), new MutableClock(START));

        assertThat(limiter.check("203.0.113.40", "alice@example.com").allowed()).isTrue();
    }

    private static void assertInvalid(
            java.util.function.Consumer<RateLimitProperties> mutation, String variableName) {
        RateLimitProperties properties = properties();
        mutation.accept(properties);

        assertThatThrownBy(() -> new LoginRateLimiter(properties, new MutableClock(START)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(variableName)
                .hasMessageNotContaining("203.0.113");
    }

    private static RateLimitProperties properties() {
        return new RateLimitProperties();
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
