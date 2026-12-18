package com.openkindlerss.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String publicBaseUrl = "http://127.0.0.1:5173";
    private List<String> allowedLoginEmails = new ArrayList<>();
    private Duration loginTokenTtl = Duration.ofMinutes(15);
    private String mailFromAddress = "no-reply@example.invalid";
    private Duration sessionTtl = Duration.ofDays(30);

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public List<String> getAllowedLoginEmails() {
        return allowedLoginEmails;
    }

    public void setAllowedLoginEmails(List<String> allowedLoginEmails) {
        this.allowedLoginEmails = allowedLoginEmails == null ? new ArrayList<>() : allowedLoginEmails;
    }

    public Duration getLoginTokenTtl() {
        return loginTokenTtl;
    }

    public void setLoginTokenTtl(Duration loginTokenTtl) {
        this.loginTokenTtl = loginTokenTtl;
    }

    public String getMailFromAddress() {
        return mailFromAddress;
    }

    public void setMailFromAddress(String mailFromAddress) {
        this.mailFromAddress = mailFromAddress;
    }

    public Duration getSessionTtl() {
        return sessionTtl;
    }

    public void setSessionTtl(Duration sessionTtl) {
        this.sessionTtl = sessionTtl;
    }

    /**
     * 公开访问地址是否为 HTTPS；会话 Cookie 的 Secure 属性据此推导。
     */
    public boolean usesHttpsPublicBaseUrl() {
        return publicBaseUrl != null
            && publicBaseUrl.strip().regionMatches(true, 0, "https://", 0, "https://".length());
    }
}
