package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.security.AuthRequestLimiter;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.user.dto.UserDto.RefreshTokenRequest;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.service.RefreshSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth/user")
@RequiredArgsConstructor
@Tag(name = "로그인 세션 관리", description = "액세스 토큰을 갱신하거나 현재 로그인 세션을 종료하는 API")
public class RefreshSessionController {

    private final RefreshSessionService sessions;
    private final AuthRequestLimiter authRequests;

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "액세스 토큰 갱신", description = "**필수 값:** 요청 본문의 `refreshToken`. 로그인 또는 이전 갱신 응답에서 받은 최신 값을 사용합니다.\n\n새 액세스 토큰과 리프레시 토큰, 토큰 종류와 액세스 토큰 유효 시간(초)을 반환합니다. 앱에 저장한 두 토큰을 새 값으로 교체해야 합니다. 리프레시 토큰은 갱신할 때마다 교체되며 유효 기간은 갱신 시점부터 30일입니다. 이미 사용한 리프레시 토큰을 다시 보내면 해당 로그인 세션이 종료되므로 갱신 요청을 동시에 보내지 마세요.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "새 액세스 토큰과 리프레시 토큰 반환. 응답 캐시 금지"),
            @ApiResponse(responseCode = "400", description = "리프레시 토큰 누락 또는 형식 오류. 영문·숫자·밑줄·하이픈으로 이루어진 43자리 값 필요"),
            @ApiResponse(responseCode = "401", description = "리프레시 토큰 만료·폐기·재사용 또는 유효하지 않은 세션. 다시 로그인 필요"),
            @ApiResponse(responseCode = "429", description = "IP별 토큰 갱신 요청 한도 초과")
    })
    public ResponseEntity<TokenResponse> refresh(
            @Valid @RequestBody RefreshTokenRequest request,
            HttpServletRequest httpRequest
    ) {
        authRequests.checkTokenRefresh(httpRequest);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sessions.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    @SecurityRequirements
    @Operation(summary = "현재 기기의 로그인 세션 종료", description = "**필수 값:** 요청 본문의 `refreshToken`.\n\n토큰에 해당하는 로그인 세션을 폐기합니다. 해당 세션의 액세스 토큰과 리프레시 토큰은 이후 사용할 수 없습니다. 앱에서도 저장한 토큰을 삭제하세요. 이미 폐기되었거나 존재하지 않는 토큰도 형식이 올바르면 204를 반환합니다. 다른 기기의 로그인 세션은 유지됩니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "로그아웃 처리 완료. 응답 본문 없음"),
            @ApiResponse(responseCode = "400", description = "리프레시 토큰 누락 또는 형식 오류")
    })
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        sessions.revoke(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout/current")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "인증된 현재 로그인 세션 종료", description = "Bearer 액세스 토큰으로 검증된 현재 세션만 종료합니다. 요청 본문은 필요하지 않습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "현재 로그인 세션 종료 완료"),
            @ApiResponse(responseCode = "401", description = "활성 세션에 연결된 유효한 액세스 토큰이 필요합니다.")
    })
    public ResponseEntity<Void> logoutCurrent(@AuthenticationPrincipal JwtPrincipal principal) {
        sessions.revokeCurrent(principal);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
