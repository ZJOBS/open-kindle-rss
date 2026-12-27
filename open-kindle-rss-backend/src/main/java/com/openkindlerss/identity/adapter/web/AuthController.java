package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.identity.application.LoginTokenVerificationService;
import com.openkindlerss.identity.application.MagicLinkService;
import com.openkindlerss.identity.application.SessionAuthenticationService;
import com.openkindlerss.identity.domain.UserAccount;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证 API：magic link 登录请求、令牌校验、当前会话与登出。
 *
 * @author zhangjie
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "认证", description = "magic link 登录、会话查询与登出")
public class AuthController {

    public static final String SESSION_COOKIE_NAME = SessionCookies.COOKIE_NAME;
    public static final String CSRF_HEADER_NAME = CsrfTokens.HEADER_NAME;

    private static final String CONFIRMATION =
        "If the address is allowed, a sign-in link has been sent.";
    private static final String INVALID_TOKEN_MESSAGE = "Sign-in link is invalid or expired.";

    private final MagicLinkService magicLinkService;
    private final LoginTokenVerificationService verificationService;
    private final SessionAuthenticationService sessionAuthenticationService;
    private final SessionCookies sessionCookies;

    public AuthController(
        MagicLinkService magicLinkService,
        LoginTokenVerificationService verificationService,
        SessionAuthenticationService sessionAuthenticationService,
        SessionCookies sessionCookies) {
        this.magicLinkService = magicLinkService;
        this.verificationService = verificationService;
        this.sessionAuthenticationService = sessionAuthenticationService;
        this.sessionCookies = sessionCookies;
    }

    @PostMapping("/magic-link")
    @Operation(
        operationId = "requestMagicLink",
        summary = "请求登录 magic link",
        description = "对允许登录的邮箱发送一次性登录链接；无论邮箱是否存在均返回 202 与统一确认文案。")
    ResponseEntity<MagicLinkRequestResponse> requestMagicLink(
        @Valid @RequestBody MagicLinkRequest request, HttpServletRequest servletRequest) {
        magicLinkService.requestMagicLink(request.email(), servletRequest.getRemoteAddr());
        return ResponseEntity.accepted().body(new MagicLinkRequestResponse(CONFIRMATION));
    }

    @PostMapping("/verify")
    @Operation(
        operationId = "verifyMagicLink",
        summary = "校验 magic link 并建立会话",
        description = "成功时写入 HttpOnly okr_session Cookie，并返回当前用户、会话过期时间与匹配的 CSRF 令牌。")
    ResponseEntity<SessionResponse> verify(@Valid @RequestBody VerifyRequest request) {
        LoginTokenVerificationService.VerifiedSession session = verificationService.verify(request.token())
            .orElseThrow(() -> new ApiException(
                HttpStatus.UNAUTHORIZED, "INVALID_OR_EXPIRED_TOKEN", INVALID_TOKEN_MESSAGE));

        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, sessionCookies.create(session.rawSessionToken()).toString())
            .body(sessionResponse(session.user(), session.expiresAt(), session.rawSessionToken()));
    }

    @GetMapping("/me")
    @Operation(
        operationId = "getCurrentSession",
        summary = "读取当前登录会话",
        description = "返回当前用户、会话过期时间与匹配的 CSRF 令牌。")
    ResponseEntity<SessionResponse> me(
        AuthenticatedSession session, HttpServletRequest servletRequest) {
        String rawSessionToken = sessionCookies.read(servletRequest)
            .orElseThrow(AuthInterceptor::unauthenticated);
        return ResponseEntity.ok(
            sessionResponse(session.user(), session.expiresAt(), rawSessionToken));
    }

    @PostMapping("/logout")
    @Operation(
        operationId = "logout",
        summary = "登出当前会话",
        description = "撤销当前会话并清除 Cookie；未携带会话 Cookie 时幂等返回 204。")
    ResponseEntity<Void> logout(HttpServletRequest servletRequest) {
        sessionCookies.read(servletRequest).ifPresent(sessionAuthenticationService::logout);
        return ResponseEntity.status(HttpStatus.NO_CONTENT)
            .header(HttpHeaders.SET_COOKIE, sessionCookies.clear().toString())
            .build();
    }

    private static SessionResponse sessionResponse(
        UserAccount user, Instant expiresAt, String rawSessionToken) {
        return new SessionResponse(
            new UserView(user.id(), user.emailNormalized()),
            new SessionView(expiresAt),
            CsrfTokens.derive(rawSessionToken));
    }

    @Schema(description = "magic link 登录请求")
    public record MagicLinkRequest(
        @Schema(description = "允许登录的邮箱地址")
        @NotBlank @Size(max = 320) String email) {
    }

    @Schema(description = "magic link 请求的确认响应")
    public record MagicLinkRequestResponse(
        @Schema(
            description = "统一确认文案，不暴露邮箱是否存在或限流细节",
            example = "If the address is allowed, a sign-in link has been sent.")
        String message) {
    }

    @Schema(description = "magic link 令牌校验请求")
    public record VerifyRequest(
        @Schema(description = "邮件链接中携带的一次性不透明登录令牌")
        @NotBlank @Size(max = 512) String token) {
    }

    @Schema(description = "登录会话响应；同时返回后续写请求所需的 CSRF 令牌")
    public record SessionResponse(
        @Schema(description = "当前登录用户") UserView user,
        @Schema(description = "当前会话元数据") SessionView session,
        @Schema(description = "与当前会话绑定、用于 X-CSRF-Token 的令牌值") String csrfToken) {
    }

    @Schema(description = "当前登录用户公开信息")
    public record UserView(
        @Schema(description = "用户主键", format = "uuid") UUID id,
        @Schema(description = "当前用户邮箱地址；不会返回其他用户邮箱") String email) {
    }

    @Schema(description = "会话有效期信息")
    public record SessionView(
        @Schema(description = "会话过期时间（UTC）", format = "date-time") Instant expiresAt) {
    }
}
