package com.openkindlerss.identity.adapter.web;

import com.openkindlerss.identity.application.MagicLinkService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final String CONFIRMATION =
            "If the address is allowed, a sign-in link has been sent.";

    private final MagicLinkService magicLinkService;

    public AuthController(MagicLinkService magicLinkService) {
        this.magicLinkService = magicLinkService;
    }

    @PostMapping("/magic-link")
    ResponseEntity<MagicLinkRequestResponse> requestMagicLink(
            @Valid @RequestBody MagicLinkRequest request, HttpServletRequest servletRequest) {
        magicLinkService.requestMagicLink(request.email(), servletRequest.getRemoteAddr());
        return ResponseEntity.accepted().body(new MagicLinkRequestResponse(CONFIRMATION));
    }

    public record MagicLinkRequest(@NotBlank @Size(max = 320) String email) {
    }

    public record MagicLinkRequestResponse(String message) {
    }
}
