package com.openkindlerss.identity.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.config.AppProperties;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.web.MockHttpServletRequest;

class SessionCookiesTest {

    @Test
    void httpsPublicBaseUrlAddsSecureToSetAndClearCookies() {
        SessionCookies cookies = new SessionCookies(properties("https://reader.example.test"));

        String setCookie = cookies.create("raw-token").toString();
        assertThat(setCookie)
                .contains(SessionCookies.COOKIE_NAME + "=raw-token")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .contains("Max-Age=2592000");

        String clearCookie = cookies.clear().toString();
        assertThat(clearCookie)
                .contains(SessionCookies.COOKIE_NAME + "=")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .contains("Max-Age=0");
    }

    @Test
    void httpPublicBaseUrlOmitsSecure() {
        SessionCookies cookies = new SessionCookies(properties("http://127.0.0.1:5173"));

        ResponseCookie setCookie = cookies.create("raw-token");
        assertThat(setCookie.toString()).doesNotContain("Secure");
        assertThat(cookies.clear().toString()).doesNotContain("Secure");
    }

    @Test
    void readsOnlyNonBlankSessionCookieValue() {
        SessionCookies cookies = new SessionCookies(properties("http://127.0.0.1:5173"));

        assertThat(cookies.read(new MockHttpServletRequest())).isEmpty();

        MockHttpServletRequest otherCookieRequest = new MockHttpServletRequest();
        otherCookieRequest.setCookies(new Cookie("other", "value"));
        assertThat(cookies.read(otherCookieRequest)).isEmpty();

        MockHttpServletRequest blankRequest = new MockHttpServletRequest();
        blankRequest.setCookies(new Cookie(SessionCookies.COOKIE_NAME, " "));
        assertThat(cookies.read(blankRequest)).isEmpty();

        MockHttpServletRequest validRequest = new MockHttpServletRequest();
        validRequest.setCookies(
                new Cookie("other", "value"),
                new Cookie(SessionCookies.COOKIE_NAME, "raw-token"));
        assertThat(cookies.read(validRequest)).contains("raw-token");
    }

    private static AppProperties properties(String publicBaseUrl) {
        AppProperties properties = new AppProperties();
        properties.setPublicBaseUrl(publicBaseUrl);
        properties.setSessionTtl(Duration.ofDays(30));
        return properties;
    }
}
