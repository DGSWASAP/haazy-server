package com.haazy.org.backend.user.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "사용자 인증", description = "이메일 인증, 회원가입, 가입 여부 확인 및 로그인 API. 모두 인증 없이 호출할 수 있습니다.")
@SecurityRequirements
public class AuthPageConfigController {
    private final String clientId;

    public AuthPageConfigController(@Value("${google.client-id:}") String clientId) {
        this.clientId = clientId.trim();
    }

    @GetMapping("/auth/user/google-config")
    @Operation(summary = "Google 로그인 공개 설정 조회", description = "로그인 화면에 필요한 Google Client ID를 반환합니다. Client ID가 빈 문자열이면 Google 로그인이 설정되지 않은 상태입니다. 요청 본문과 필수 입력값은 없습니다.")
    @ApiResponse(responseCode = "200", description = "공개 Google Client ID 반환")
    public ResponseEntity<GoogleConfig> googleConfig() {
        // OAuth client IDs are public identifiers; never expose a client secret here.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new GoogleConfig(clientId));
    }

    public record GoogleConfig(
            @Schema(description = "Google Identity Services의 공개 Client ID. 미설정 시 빈 문자열") String clientId
    ) {}
}
