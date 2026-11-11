package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.user.service.WithdrawalPreviewService;
import com.haazy.org.backend.user.service.WithdrawalPreviewService.Preview;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Tag(name = "마이페이지")
@SecurityRequirement(name = "bearerAuth")
public class WithdrawalPreviewController {

    private final WithdrawalPreviewService withdrawal;

    @GetMapping("/api/users/me/withdrawal")
    @Operation(summary = "회원 탈퇴 사전 조회", description = """
            Bearer JWT의 사용자 ID로 현재 원장 잔액과 모집 중인 일, 미완료 심부름, 남은 포인트 보관·정산을 조회합니다.
            요청 본문과 경로 사용자 ID는 사용하지 않습니다. 응답은 참고용이며 탈퇴를 승인하거나 실행하지 않습니다.
            """)
    @ApiResponse(responseCode = "200", description = "포인트 잔액과 현재 조회 가능한 차단 사유 반환")
    @ApiResponse(responseCode = "401", description = "유효한 본인 Bearer JWT가 필요합니다.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Preview> preview(@AuthenticationPrincipal JwtPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(withdrawal.getPreview(principal.id()));
    }
}
