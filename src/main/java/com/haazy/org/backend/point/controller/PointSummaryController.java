package com.haazy.org.backend.point.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.point.dto.PointSummaryDto;
import com.haazy.org.backend.point.service.PointSummaryService;
import com.haazy.org.backend.security.JwtPrincipal;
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
public class PointSummaryController {
    private final PointSummaryService summaries;

    @GetMapping("/api/points/me/summary")
    @Operation(summary = "내 포인트 잔액·활동 통계", description = "JWT 본인의 확정 잔액·보관액·사용 가능액·지급 대기액과 활동 통계를 한 번의 DB 조회로 반환합니다. 금액은 P이며 전체 원장을 합산합니다. availableBalance는 confirmedBalance-reservedPoints입니다. 보관 기록 없는 유료 수행 건이 있으면 pendingRewardPoints는 null, pendingRewardPointsKnown은 false이므로 앱은 —로 표시합니다. 원장보다 보관액이 많으면 availableBalance는 null, balanceConsistent는 false입니다. 기록이 없는 정상 계정은 금액·집계가 0입니다. completedErrandCount는 수행자로 완료한 건만, communityPostCount는 현재 존재하는 커뮤니티 글만 셉니다. 페이지 조건은 없으며 다른 사용자 ID를 전달해도 조회 대상을 바꿀 수 없습니다.")
    @ApiResponse(responseCode = "200", description = "본인의 전체 포인트와 활동 집계",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = PointSummaryDto.class)))
    @ApiResponse(responseCode = "401", description = "유효한 Bearer JWT 필요",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "회원 없음(USER_NOT_FOUND)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<PointSummaryDto> getSummary(@AuthenticationPrincipal JwtPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(summaries.getSummary(principal.id()));
    }
}
