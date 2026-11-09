package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.security.AuthRequestLimiter;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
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
@Tag(name = "소셜 계정 연결", description = "로그인한 기존 계정에 같은 이메일의 학교 Google Workspace 계정을 연결하는 API. 현재 비밀번호 확인과 Bearer 토큰이 필요합니다.")
@SecurityRequirement(name = "bearerAuth")
public class SocialLinkController {

    private final UserService users;
    private final AuthRequestLimiter authRequests;

    @PostMapping("/google")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "내 계정에 Google 연결", description = "**필수 값:** 로그인한 사용자의 Bearer 토큰과 요청 본문의 `currentPassword`, `googleIdToken`.\n\n현재 Haazy 비밀번호와 Google ID 토큰을 확인한 뒤 Google 계정을 연결합니다. Google에서 인증한 이메일은 현재 Haazy 계정 이메일과 같아야 합니다. 연결 후 Google 로그인으로 기존 계정을 사용할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Google 계정 연결 완료. 응답 본문 없음"),
            @ApiResponse(responseCode = "400", description = "필수 값 누락 또는 길이 제한 초과"),
            @ApiResponse(responseCode = "401", description = "로그인 토큰·Google ID 토큰이 유효하지 않거나 현재 비밀번호·이메일 불일치"),
            @ApiResponse(responseCode = "404", description = "연결할 Haazy 사용자를 찾을 수 없음"),
            @ApiResponse(responseCode = "409", description = "다른 Google 계정이 연결되어 있거나 해당 소셜 계정이 이미 사용 중"),
            @ApiResponse(responseCode = "429", description = "계정별 Google 연동 또는 IP별 현재 비밀번호 확인 한도 초과"),
            @ApiResponse(responseCode = "503", description = "Google 인증 서비스를 사용할 수 없음")
    })
    public void linkGoogle(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody GoogleLink request,
            HttpServletRequest httpRequest
    ) {
        authRequests.checkGoogleLink(httpRequest, principal.id());
        users.linkGoogle(principal.id(), request.currentPassword(), request.googleIdToken());
    }

    public record GoogleLink(@Schema(description = "현재 Haazy 계정 비밀번호. UTF-8 기준 최대 72바이트") @NotBlank @Size(max = 72) String currentPassword,
                             @Schema(description = "Haazy Google Client ID를 대상으로 발급받은 Google ID 토큰") @NotBlank @Size(max = 8192) String googleIdToken) {
    }
}
