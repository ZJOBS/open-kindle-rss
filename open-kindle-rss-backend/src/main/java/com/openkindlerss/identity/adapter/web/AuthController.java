package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.common.web.ApiException;
import com.openkindlerss.config.AppProperties;
import com.openkindlerss.identity.application.LoginTokenVerificationService;
import com.openkindlerss.identity.application.MagicLinkService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    public static final String SESSION_COOKIE_NAME = "okr_session";

    private static final String CONFIRMATION =
            "If the address is allowed, a sign-in link has been sent.";
    private static final String INVALID_TOKEN_MESSAGE = "Sign-in link is invalid or expired.";

    private final MagicLinkService magicLinkService;
    private final LoginTokenVerificationService verificationService;
    private final AppProperties properties;

    public AuthController(
            MagicLinkService magicLinkService,
            LoginTokenVerificationService verificationService,
            AppProperties properties) {
        this.magicLinkService = magicLinkService;
        this.verificationService = verificationService;
        this.properties = properties;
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

        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE_NAME, session.rawSessionToken())
                .httpOnly(true)
                .secure(properties.usesHttpsPublicBaseUrl())
                .sameSite("Lax")
                .path("/")
                .maxAge(properties.getSessionTtl())
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new VerifyResponse(new UserView(
                        session.user().id(), session.user().emailNormalized())));
    }

    public record MagicLinkRequest(@NotBlank @Size(max = 320) String email) {
    }

    public record MagicLinkRequestResponse(String message) {
    }

    public record VerifyRequest(@NotBlank @Size(max = 512) String token) {
    }

    public record VerifyResponse(UserView user) {
    }

    public record UserView(UUID id, String email) {
    }
}
