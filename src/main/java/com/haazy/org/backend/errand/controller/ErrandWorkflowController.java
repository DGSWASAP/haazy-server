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

@RestController @RequestMapping(value="/api/errands",produces="application/json") @RequiredArgsConstructor
@Tag(name="심부름 진행",description="신청·선정·완료·취소·검토 의견. 모든 요청은 Bearer JWT 필요")
@SecurityRequirement(name="bearerAuth")
@ApiResponse(responseCode="400",description="입력·페이지 조건 오류(VALIDATION_FAILED)",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="401",description="인증 필요",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="403",description="당사자 권한 없음(ERRAND_ACCESS_DENIED) 또는 새 매칭 제한(INTERACTION_BLOCKED)",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="404",description="글·신청·완료/취소 요청·보관 기록 없음",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="409",description="단계 충돌·검토 이관·요청 ID 충돌·매칭 후보 없음(ERRAND_STATE_CONFLICT/ERRAND_REVIEW_REQUIRED/ERRAND_REQUEST_CONFLICT/ERRAND_NO_MATCH_CANDIDATE)",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))
public class ErrandWorkflowController {
    private final ErrandWorkflowService workflow;

    @PostMapping("/{id}/applications")
    @Operation(summary="심부름 신청",description="작성자를 제외한 로그인 회원이 MATCHING 글에 신청합니다. requestId(UUID) 필수, message 최대 500자. 재시도 키를 재사용하며 활성 신청이 있으면 같은 신청을 반환합니다. 철회 후 새 UUID로 재신청할 수 있고 이전 키 재전송은 철회된 결과를 유지합니다.")
    @ApiResponse(responseCode="200",description="신청 또는 기존 신청 결과")
    public ResponseEntity<ApplicationResponse> apply(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@Valid @RequestBody ApplicationRequest r) {
        return ok(workflow.apply(id,p.id(),r));
    }
    @PostMapping("/{id}/applications/{applicationId}/withdraw")
    @Operation(summary="본인 신청 철회",description="MATCHING 단계의 APPLIED 신청자만 철회할 수 있습니다. 같은 철회의 재시도는 기존 결과를 반환합니다. 선정 후에는 취소 합의 절차를 사용합니다.")
    @ApiResponse(responseCode="200",description="철회된 신청")
    public ResponseEntity<ApplicationResponse> withdraw(@PathVariable @Positive Long id,@PathVariable @Positive Long applicationId,@AuthenticationPrincipal JwtPrincipal p) {
        return ok(workflow.withdraw(id,applicationId,p.id()));
    }
    @GetMapping("/{id}/applications")
    @Operation(summary="작성자의 신청자 목록 조회",description="작성자만 전체 신청 이력을 조회합니다. 신청 시각·ID 오름차순. page 0부터, size 기본 20·최대 100. 비어 있으면 content: [].")
    @ApiResponse(responseCode="200",description="신청자 페이지")
    public ResponseEntity<PageResponse<ApplicationResponse>> applications(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ok(workflow.listApplications(id,p.id(),page,size));
    }
    @GetMapping("/me/applications")
    @Operation(summary="내 심부름 신청 이력",description="JWT 본인의 신청만 최신 신청 시각·ID 내림차순으로 조회합니다. page 0부터, size 기본 20·최대 100. 철회·선정·거절 이력도 포함합니다.")
    @ApiResponse(responseCode="200",description="본인 신청 페이지")
    public ResponseEntity<PageResponse<ApplicationResponse>> myApplications(@AuthenticationPrincipal JwtPrincipal p,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ok(workflow.myApplications(p.id(),page,size));
    }
    @PostMapping("/{id}/applications/{applicationId}/select")
    @Operation(summary="작성자의 수행자 선정",description="작성자가 APPLIED 신청 중 한 명을 선정합니다. 보관된 보상이 있어야 하며 다른 신청은 REJECTED가 됩니다. 동시 선정도 한 명만 확정하고 같은 선정의 재시도는 현재 상태를 반환합니다.")
    @ApiResponse(responseCode="200",description="선정된 심부름 흐름")
    public ResponseEntity<WorkflowResponse> select(@PathVariable @Positive Long id,@PathVariable @Positive Long applicationId,@AuthenticationPrincipal JwtPrincipal p) {
        return ok(workflow.select(id,applicationId,p.id()));
    }
    @PostMapping("/{id}/random-match")
    @Operation(summary="작성자의 무작위 수행자 매칭",description="작성자만 호출합니다. 요청 본문은 없습니다. APPLIED 신청자 중 작성자 본인·탈퇴 회원·차단 관계를 제외한 후보 한 명을 같은 확률로 선정하며, 선정 처리는 수동 선정과 같습니다(보관 보상 필요, 다른 신청은 REJECTED). "
            +"이미 수행자가 정해졌으면 기존 결과를 newlyMatched=false로 반환합니다. 동시 요청도 한 명만 배정합니다. 후보가 없으면 상태를 바꾸지 않고 409 ERRAND_NO_MATCH_CANDIDATE, 작성자가 아니면 403 ERRAND_ACCESS_DENIED입니다.")
    @ApiResponse(responseCode="200",description="새 매칭 또는 기존 매칭 결과")
    public ResponseEntity<RandomMatchResponse> randomMatch(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p) {
        return ok(workflow.randomMatch(id,p.id()));
    }
    @GetMapping("/{id}/workflow")
    @Operation(summary="심부름 진행 상세 조회",description="요청자·선정된 수행자·관리자만 조회합니다. 세부 workflowStatus·현재 요청·최초 시각과 기한·권한을 반환합니다. 만료된 대기는 조회 시에도 UNDER_REVIEW로 확정하며 자동 정산하지 않습니다. 기존 글 status는 MATCHING/IN_PROGRESS/COMPLETED/CANCELLED를 유지합니다.")
    @ApiResponse(responseCode="200",description="당사자별 진행 상태와 권한")
    public ResponseEntity<WorkflowResponse> get(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p) {return ok(workflow.getWorkflow(id,p.id()));}

    @PostMapping("/{id}/completion-requests")
    @Operation(summary="수행자의 완료 요청",description="선정된 수행자만 요청합니다. requestId UUID 필수, reason 최대 1000자. 보상은 계속 보관하고 COMPLETION_PENDING으로 전환합니다. 같은 대기 요청의 반복은 UUID가 달라도 최초 requestedAt·48시간 deadlineAt을 유지합니다.")
    @ApiResponse(responseCode="200",description="완료 요청 또는 기존 대기 결과")
    public ResponseEntity<WorkflowResponse> complete(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@Valid @RequestBody ActionRequest r) {return ok(workflow.requestCompletion(id,p.id(),r));}

    @PostMapping("/{id}/cancellation-requests")
    @Operation(summary="심부름 취소 요청",description="requestId UUID와 reason(공백 제외 필수·최대 1000자)을 보냅니다. 선정 전에는 요청자가 즉시 취소·보관 해제합니다. 선정 후에는 당사자 중 한 명이 요청하고 상대방의 AGREE가 필요합니다. 반복 요청은 최초 48시간 기한을 유지합니다.")
    @ApiResponse(responseCode="200",description="즉시 취소 또는 취소 합의 대기")
    public ResponseEntity<WorkflowResponse> cancel(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@Valid @RequestBody ActionRequest r) {return ok(workflow.requestCancellation(id,p.id(),r));}

    @PostMapping("/{id}/actions/{actionId}/respond")
    @Operation(summary="완료 확인·취소 응답",description="완료 요청은 요청자만, 취소 요청은 요청을 시작하지 않은 상대방만 응답합니다. decision=AGREE면 완료 전액 이전 또는 취소 보관 해제, DISAGREE면 reason 필수로 운영자 검토에 이관합니다. 기한 도달 시에도 검토로 이관하고 409를 반환합니다. UNDER_REVIEW 이후 당사자의 AGREE는 허용되지 않습니다.")
    @ApiResponse(responseCode="200",description="최종 확정 또는 이견에 따른 검토 이관")
    public ResponseEntity<WorkflowResponse> respond(@PathVariable @Positive Long id,@PathVariable @Positive Long actionId,@AuthenticationPrincipal JwtPrincipal p,@Valid @RequestBody RespondRequest r) {return ok(workflow.respond(id,actionId,p.id(),r));}

    @PostMapping("/{id}/actions/{actionId}/review")
    @Operation(summary="당사자의 운영자 검토 요청",description="현재 완료·취소 요청에 이견이 있으면 당사자가 reason(최대 1000자)으로 검토를 요청합니다. 반복 이관은 기존 검토 시각과 기한을 유지하며 새 사건을 만들지 않습니다.")
    @ApiResponse(responseCode="200",description="보관 유지 중인 검토 상태")
    public ResponseEntity<WorkflowResponse> review(@PathVariable @Positive Long id,@PathVariable @Positive Long actionId,@AuthenticationPrincipal JwtPrincipal p,@Valid @RequestBody ReviewRequest r) {return ok(workflow.requestReview(id,actionId,p.id(),r));}

    @PostMapping("/{id}/actions/{actionId}/opinions")
    @Operation(summary="검토 중 당사자 의견 제출",description="UNDER_REVIEW에서 당사자만 제출합니다. requestId UUID·content(최대 2000자) 필수. 같은 키·같은 내용은 같은 의견을 반환하며 다른 내용은 409입니다. 의견은 기한을 변경하거나 당사자 정산을 허용하지 않습니다.")
    @ApiResponse(responseCode="200",description="저장된 의견 또는 재시도 결과")
    public ResponseEntity<OpinionResponse> opinion(@PathVariable @Positive Long id,@PathVariable @Positive Long actionId,@AuthenticationPrincipal JwtPrincipal p,@Valid @RequestBody OpinionRequest r) {return ok(workflow.submitOpinion(id,actionId,p.id(),r));}

    @GetMapping("/{id}/actions/{actionId}/opinions")
    @Operation(summary="당사자·관리자의 검토 의견 조회",description="요청자·선정된 수행자·관리자만 열람합니다. 작성 시각·ID 오름차순이며 page 0부터, size 기본 20·최대 100입니다. 비어 있으면 content: [].")
    @ApiResponse(responseCode="200",description="의견 페이지")
    public ResponseEntity<PageResponse<OpinionResponse>> opinions(@PathVariable @Positive Long id,@PathVariable @Positive Long actionId,@AuthenticationPrincipal JwtPrincipal p,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {return ok(workflow.listOpinions(id,actionId,p.id(),page,size));}

    private static <T> ResponseEntity<T> ok(T body) {return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
}
