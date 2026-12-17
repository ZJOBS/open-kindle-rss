package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.identity.application.AuthenticatedSession;
import com.openkindlerss.identity.application.LoginTokenVerificationService;
import com.openkindlerss.identity.application.MagicLinkService;
import com.openkindlerss.identity.application.SessionAuthenticationService;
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

    private static final String CONFIRMATION =
            "If the address is allowed, a sign-in link has been sent.";
    private static final String INVALID_TOKEN_MESSAGE = "Sign-in link is invalid or expired.";
    private static final String AUTHENTICATION_REQUIRED_MESSAGE = "Authentication is required.";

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
    ResponseEntity<VerifyResponse> verify(@Valid @RequestBody VerifyRequest request) {
        LoginTokenVerificationService.VerifiedSession session = verificationService.verify(request.token())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED, "INVALID_OR_EXPIRED_TOKEN", INVALID_TOKEN_MESSAGE));

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookies.create(session.rawSessionToken()).toString())
                .body(new VerifyResponse(new UserView(
                        session.user().id(), session.user().emailNormalized())));
    }

    @GetMapping("/me")
    ResponseEntity<MeResponse> me(HttpServletRequest servletRequest) {
        AuthenticatedSession session = currentSession(servletRequest);
        return ResponseEntity.ok(new MeResponse(
                new UserView(session.user().id(), session.user().emailNormalized()),
                new SessionView(session.expiresAt())));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest servletRequest) {
        sessionCookies.read(servletRequest).ifPresent(sessionAuthenticationService::logout);
        return ResponseEntity.status(HttpStatus.NO_CONTENT)
                .header(HttpHeaders.SET_COOKIE, sessionCookies.clear().toString())
                .build();
    }

    private AuthenticatedSession currentSession(HttpServletRequest servletRequest) {
        return sessionCookies.read(servletRequest)
                .flatMap(sessionAuthenticationService::authenticate)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", AUTHENTICATION_REQUIRED_MESSAGE));
    }

    public record MagicLinkRequest(@NotBlank @Size(max = 320) String email) {
    }

    public record MagicLinkRequestResponse(String message) {
    }

    public record VerifyRequest(@NotBlank @Size(max = 512) String token) {
    }

    public record VerifyResponse(UserView user) {
    }

    public record MeResponse(UserView user, SessionView session) {
    }

    public record UserView(UUID id, String email) {
    }

    public record SessionView(Instant expiresAt) {
    }
}
