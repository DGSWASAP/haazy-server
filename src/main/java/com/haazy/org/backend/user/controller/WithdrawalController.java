package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.user.dto.WithdrawalDto.ConfirmRequest;
import com.haazy.org.backend.user.dto.WithdrawalDto.Preview;
import com.haazy.org.backend.user.service.WithdrawalService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Tag(name = "마이페이지")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/users/me/withdrawal")
public class WithdrawalController {

    private final WithdrawalService withdrawal;

    @GetMapping
    @Operation(
            summary = "회원 탈퇴 사전 조회",
            description =
                    """
                    포인트 원장 잔액, 자동 취소할 모집 수, 철회할 신청 수와 탈퇴 차단 사유를 조회합니다.
                    차단 사유가 없으면 같은 로그인 세션에서 5분 동안 쓸 수 있는 확인 토큰을 발급합니다.
                    """)
    @ApiResponse(responseCode = "200", description = "포인트 잔액, 차단 사유, 확인 토큰 반환")
    @ApiResponse(
            responseCode = "401",
            description = "유효한 본인 Bearer JWT가 필요합니다.",
            content =
                    @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Preview> preview(@AuthenticationPrincipal JwtPrincipal principal) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(withdrawal.preview(principal));
    }

    @PostMapping
    @Operation(
            summary = "회원 탈퇴 확정",
            description =
                    """
                    사전 조회의 확인 토큰과 consent=true가 필요합니다. 서버가 현재 잔액과 차단 사유를 다시 확인한 뒤
                    모집 취소와 대기 신청 철회 후 포인트를 한 번 소멸하고 개인정보를 지우며 모든 로그인 세션을 종료합니다.
                    남은 게시글은 탈퇴한 회원으로 표시합니다. 409를 받으면 사전 조회를 다시 호출해 주세요.
                    """)
    @ApiResponse(responseCode = "204", description = "회원 탈퇴 완료")
    @ApiResponse(
            responseCode = "400",
            description = "WITHDRAWAL_CONSENT_REQUIRED 또는 VALIDATION_FAILED",
            content =
                    @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "401",
            description = "유효한 본인 Bearer JWT가 필요합니다.",
            content =
                    @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "409",
            description = "WITHDRAWAL_BLOCKED 또는 WITHDRAWAL_CONFIRMATION_CHANGED",
            content =
                    @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Void> confirm(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ConfirmRequest request) {
        withdrawal.confirm(principal, request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
