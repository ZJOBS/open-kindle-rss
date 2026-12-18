package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.identity.application.LoginTokenVerificationService;
import com.openkindlerss.identity.application.MagicLinkService;
import com.openkindlerss.identity.application.SessionAuthenticationService;
import com.openkindlerss.identity.domain.UserAccount;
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

@RestController
@RequestMapping("/api/v1/auth")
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
    ResponseEntity<MagicLinkRequestResponse> requestMagicLink(
            @Valid @RequestBody MagicLinkRequest request, HttpServletRequest servletRequest) {
        magicLinkService.requestMagicLink(request.email(), servletRequest.getRemoteAddr());
        return ResponseEntity.accepted().body(new MagicLinkRequestResponse(CONFIRMATION));
    }

    @PostMapping("/verify")
    ResponseEntity<SessionResponse> verify(@Valid @RequestBody VerifyRequest request) {
        LoginTokenVerificationService.VerifiedSession session = verificationService.verify(request.token())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED, "INVALID_OR_EXPIRED_TOKEN", INVALID_TOKEN_MESSAGE));

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookies.create(session.rawSessionToken()).toString())
                .body(sessionResponse(session.user(), session.expiresAt(), session.rawSessionToken()));
    }

    @GetMapping("/me")
    ResponseEntity<SessionResponse> me(
            AuthenticatedSession session, HttpServletRequest servletRequest) {
        String rawSessionToken = sessionCookies.read(servletRequest)
                .orElseThrow(AuthInterceptor::unauthenticated);
        return ResponseEntity.ok(
                sessionResponse(session.user(), session.expiresAt(), rawSessionToken));
    }

    @PostMapping("/logout")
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

    public record MagicLinkRequest(@NotBlank @Size(max = 320) String email) {
    }

    public record MagicLinkRequestResponse(String message) {
    }

    public record VerifyRequest(@NotBlank @Size(max = 512) String token) {
    }

    public record SessionResponse(UserView user, SessionView session, String csrfToken) {
    }

    public record UserView(UUID id, String email) {
    }

    public record SessionView(Instant expiresAt) {
    }
}
