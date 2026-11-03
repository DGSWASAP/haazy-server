package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.user.dto.UserDto.RefreshTokenRequest;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.service.RefreshSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth/user")
@RequiredArgsConstructor
@SecurityRequirements
public class RefreshSessionController {

    private final RefreshSessionService sessions;

    @PostMapping("/refresh")
    @Operation(summary = "액세스 토큰 갱신", description = "응답으로 받은 새 리프레시 토큰으로 기존 값을 교체합니다.")
    public ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sessions.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    @Operation(summary = "현재 기기의 로그인 세션 종료")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        sessions.revoke(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
