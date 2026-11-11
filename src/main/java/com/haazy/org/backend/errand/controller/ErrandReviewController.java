package com.haazy.org.backend.errand.controller;

import com.haazy.org.backend.errand.dto.ErrandWorkflowDto.*;
import com.haazy.org.backend.errand.service.ErrandWorkflowService;
import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping(value="/auth/admin/errand-reviews",produces="application/json") @RequiredArgsConstructor
@Tag(name="심부름 운영자 검토") @SecurityRequirement(name="bearerAuth")
@ApiResponse(responseCode="400",description="입력 오류",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="401",description="인증 필요",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="403",description="ADMIN 권한 필요",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="404",description="글·요청·보관 기록 없음",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="409",description="이미 다른 판정 확정 또는 현재 단계 충돌",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
public class ErrandReviewController {
    private final ErrandWorkflowService workflow;
    @GetMapping
    @Operation(summary="관리자의 미처리 심부름 검토 목록",description="ESCALATED 사건만 최초 검토 시각·ID 오름차순으로 조회합니다. page 0부터, size 기본 20·최대 100. 자동 검토 이관은 기본 60초마다 최대 100건이며 당사자 동작·진행 조회에서도 기한을 검사합니다.")
    @ApiResponse(responseCode="200",description="검토 대기 페이지")
    public ResponseEntity<PageResponse<ReviewCaseResponse>> list(@AuthenticationPrincipal JwtPrincipal p,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workflow.reviews(p.id(),page,size));
    }
    @PostMapping("/{actionId}/resolve")
    @Operation(summary="관리자의 심부름 최종 판정",description="UNDER_REVIEW의 현재 사건만 판정합니다. decision=COMPLETE는 보관 전액을 수행자에게 이전하고 CANCEL은 요청자 보관을 해제합니다. reason은 필수·최대 2000자입니다. 같은 판정 재시도는 최초 처리자·사유·시각을 유지하며 반대 판정은 409입니다. 자동 판정은 하지 않습니다.")
    @ApiResponse(responseCode="200",description="판정 및 정산이 함께 확정된 결과")
    public ResponseEntity<WorkflowResponse> resolve(@PathVariable @Positive Long actionId,@AuthenticationPrincipal JwtPrincipal p,@Valid @RequestBody ResolveRequest r) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workflow.resolveReview(actionId,p.id(),r));
    }
}
