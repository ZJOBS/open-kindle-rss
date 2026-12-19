package com.openkindlerss.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 登录请求限流配置，对应 {@code application.yaml} 中的 {@code rate-limit.login.*}。
 *
 * <p>默认值为本项目候选配置，可按部署环境调整；所有阈值必须为正数。
 *
 * @author zhangjie
 */
@ConfigurationProperties(prefix = "rate-limit")
public class RateLimitProperties {

    private Login login = new Login();

    public Login getLogin() {
        return login;
    }

    public void setLogin(Login login) {
        this.login = login == null ? new Login() : login;
    }

    /**
     * magic link 登录请求的固定窗口限流阈值。
     */
    public static class Login {

        /**
         * 单个来源 IP 在窗口内允许的登录邮件请求数。
         */
        private int perIp = 10;

        /**
         * 单个邮箱（规范化并哈希后）在窗口内允许的登录邮件请求数。
         */
        private int perEmail = 3;

        /**
         * 所有来源在窗口内允许的登录邮件请求总数。
         */
        private int global = 100;

        /**
         * 固定时间窗口长度；默认 15 分钟，允许范围 1 秒到 24 小时。
         */
        private Duration window = Duration.ofMinutes(15);

        public int getPerIp() {
            return perIp;
        }

        public void setPerIp(int perIp) {
            this.perIp = perIp;
        }

        public int getPerEmail() {
            return perEmail;
        }

        public void setPerEmail(int perEmail) {
            this.perEmail = perEmail;
        }

        public int getGlobal() {
            return global;
        }

        public void setGlobal(int global) {
            this.global = global;
        }

        public Duration getWindow() {
            return window;
        }

        public void setWindow(Duration window) {
            this.window = window;
        }
    }
}
