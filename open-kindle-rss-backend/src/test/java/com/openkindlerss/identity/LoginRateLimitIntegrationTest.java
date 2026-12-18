package com.openkindlerss.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openkindlerss.common.web.RequestIdFilter;
import com.openkindlerss.support.PostgresIntegrationTest;
import java.util.StringJoiner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class LoginRateLimitIntegrationTest extends PostgresIntegrationTest {

    private static final String ALLOWED_EMAILS = allowedEmails();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void registerRateLimitProperties(DynamicPropertyRegistry registry) {
        registry.add("app.public-base-url", () -> "https://reader.example.test");
        registry.add("app.allowed-login-emails", () -> ALLOWED_EMAILS);
        registry.add("app.login-token-ttl", () -> "15m");
        registry.add("app.mail-from-address", () -> "no-reply@example.invalid");
        registry.add("rate-limit.login.per-ip", () -> "4");
        registry.add("rate-limit.login.per-email", () -> "2");
        registry.add("rate-limit.login.global", () -> "1000");
        registry.add("rate-limit.login.window", () -> "15m");
    }

    @Test
    void perEmailLimitReturns429WithoutCreatingExtraToken() throws Exception {
        String email = "email-limit@example.com";

        magicLink("10.10.0.1", email).andExpect(status().isAccepted());
        magicLink("10.10.0.2", email).andExpect(status().isAccepted());

        MvcResult limited = magicLink("10.10.0.3", email)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(header().exists(RequestIdFilter.HEADER_NAME))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.error.message").value("Too many requests"))
                .andExpect(jsonPath("$.error.retryable").value(true))
                .andReturn();

        assertRetryAfterAndRequestId(limited);
        assertThat(loginTokenCount(email)).isEqualTo(2);
    }

    @Test
    void perIpLimitRejectsDifferentEmailsAndOtherIpStillAllowed() throws Exception {
        String ip = "10.20.0.1";

        for (int i = 1; i <= 4; i++) {
            magicLink(ip, "ip-" + i + "@example.com").andExpect(status().isAccepted());
        }

        magicLink(ip, "ip-5@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));

        magicLink("10.20.0.2", "ip-5@example.com").andExpect(status().isAccepted());
        assertThat(loginTokenCount("ip-5@example.com")).isEqualTo(1);
    }

    @Test
    void disallowedEmailsConsumeIpLimitSoResponseDoesNotRevealAllowlist() throws Exception {
        String ip = "10.30.0.1";

        for (int i = 1; i <= 4; i++) {
            magicLink(ip, "mallory-" + i + "@example.com").andExpect(status().isAccepted());
        }

        magicLink(ip, "ip-allowed@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));
    }

    private ResultActions magicLink(String remoteAddress, String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/magic-link")
                .with(request -> {
                    request.setRemoteAddr(remoteAddress);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"));
    }

    private void assertRetryAfterAndRequestId(MvcResult result) throws Exception {
        String retryAfter = result.getResponse().getHeader(HttpHeaders.RETRY_AFTER);
        assertThat(retryAfter).isNotBlank();
        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 900L);

        JsonNode error = objectMapper.readTree(result.getResponse().getContentAsString()).path("error");
        assertThat(error.path("requestId").asText())
                .isNotBlank()
                .isEqualTo(result.getResponse().getHeader(RequestIdFilter.HEADER_NAME));
    }

    private long loginTokenCount(String email) {
        Long count = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM app.login_token token
                JOIN app.app_user app_user ON app_user.id = token.user_id
                WHERE app_user.email_normalized = ?
                """,
                Long.class,
                email);
        return count == null ? 0 : count;
    }

    private static String allowedEmails() {
        StringJoiner emails = new StringJoiner(",");
        emails.add("email-limit@example.com");
        for (int i = 1; i <= 5; i++) {
            emails.add("ip-" + i + "@example.com");
        }
        emails.add("ip-allowed@example.com");
        return emails.toString();
    }
}
