package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/me/social")
@RequiredArgsConstructor
public class SocialLinkController {

    private final UserService users;
    private final NaverOAuthClient naver;

    @PostMapping("/google")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "내 계정에 Google 연결")
    public void linkGoogle(@AuthenticationPrincipal JwtPrincipal principal, @Valid @RequestBody GoogleLink request) {
        users.linkGoogle(principal.id(), request.currentPassword(), request.googleIdToken());
    }

    @PostMapping("/naver")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "내 계정에 네이버 연결")
    public void linkNaver(@AuthenticationPrincipal JwtPrincipal principal, @Valid @RequestBody NaverLink request) {
        users.linkNaver(principal.id(), request.currentPassword(), naver.authenticate(request.code(), request.state()));
    }

    public record GoogleLink(@NotBlank @Size(max = 72) String currentPassword,
                             @NotBlank @Size(max = 8192) String googleIdToken) {
    }

    public record NaverLink(@NotBlank @Size(max = 72) String currentPassword,
                            @NotBlank @Size(max = 4096) String code,
                            @NotBlank @Size(max = 256) String state) {
    }
}
