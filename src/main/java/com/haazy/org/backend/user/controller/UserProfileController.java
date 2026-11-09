package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.security.AuthRequestLimiter;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.user.dto.UserProfileDto.PasswordChangeRequest;
import com.haazy.org.backend.user.dto.UserProfileDto.Response;
import com.haazy.org.backend.user.dto.UserProfileDto.UpdateRequest;
import com.haazy.org.backend.user.service.UserProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/me")
@RequiredArgsConstructor
@Tag(name = "마이페이지", description = "본인 정보 조회·수정, 비밀번호 변경, 심부름 및 포인트 거래 내역 조회")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(responseCode = "401", description = "유효한 Bearer JWT가 필요합니다.")
@ApiResponse(responseCode = "404", description = "사용자를 찾을 수 없습니다.")
public class UserProfileController {

    private final UserProfileService userProfileService;
    private final AuthRequestLimiter authRequests;

    @GetMapping
    @Operation(summary = "내 정보 조회", description = "JWT의 사용자 ID로 본인 정보와 현재 포인트 잔액(pointBalance)을 조회합니다. 포인트는 본인의 적립·차감 거래 합계이며 내역이 없으면 0입니다. 비밀번호와 소셜 계정 식별자는 반환하지 않습니다.")
    @ApiResponse(responseCode = "200", description = "본인의 ID·이메일·이름·닉네임·등급·가입일·포인트 잔액 반환")
    public ResponseEntity<Response> getProfile(@AuthenticationPrincipal JwtPrincipal principal) {
        return ResponseEntity.ok(userProfileService.getProfile(principal.id()));
    }

    @PatchMapping
    @Operation(summary = "내 정보 수정", description = "name·nickname 중 변경할 값만 전송합니다. 각각 최대 30자이며 앞뒤 공백을 제거합니다. 최소 한 개 값이 필요하고 이메일·등급은 변경할 수 없습니다.")
    @ApiResponse(responseCode = "200", description = "수정된 본인 정보와 현재 포인트 잔액 반환")
    @ApiResponse(responseCode = "400", description = "수정값 없음, 공백 또는 길이 제한 위반")
    public ResponseEntity<Response> updateProfile(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody UpdateRequest request
    ) {
        return ResponseEntity.ok(userProfileService.updateProfile(principal.id(), request));
    }

    @PatchMapping("/password")
    @Operation(summary = "내 비밀번호 변경", description = "필수 값은 currentPassword와 newPassword입니다. 현재 비밀번호가 일치할 때 새 비밀번호를 BCrypt로 저장하고 기존 액세스·리프레시 토큰을 무효화합니다.")
    @ApiResponse(responseCode = "204", description = "비밀번호 변경 완료. 응답 본문 없음")
    @ApiResponse(responseCode = "400", description = "현재 비밀번호 불일치(INVALID_CURRENT_PASSWORD) 또는 새 비밀번호 정책 위반")
    @ApiResponse(responseCode = "429", description = "계정별 비밀번호 변경 또는 IP별 현재 비밀번호 확인 한도 초과")
    public ResponseEntity<Void> changePassword(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody PasswordChangeRequest request,
            HttpServletRequest httpRequest
    ) {
        authRequests.checkPasswordChange(httpRequest, principal.id());
        userProfileService.changePassword(principal.id(), request);
        return ResponseEntity.noContent().build();
    }
}
