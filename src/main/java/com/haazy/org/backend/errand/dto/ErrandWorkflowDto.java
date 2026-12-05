package com.haazy.org.backend.errand.dto;

import static com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.*;
import com.haazy.org.backend.errand.entity.*;
import com.haazy.org.backend.errand.repository.ErrandApplicationRepository.ApplicationListRow;
import com.haazy.org.backend.errand.repository.ErrandApplicationRepository.ApplicantDisplay;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.user.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;

public final class ErrandWorkflowDto {
    private ErrandWorkflowDto() {}
    public record ApplicationRequest(@NotNull UUID requestId,@Size(max=500) String message) {}
    public record ActionRequest(@NotNull UUID requestId,@Size(max=1000) String reason) {}
    public record RespondRequest(@NotNull ResponseDecision decision,@Size(max=1000) String reason) {}
    public record ReviewRequest(@NotBlank @Size(max=1000) String reason) {}
    public record OpinionRequest(@NotNull UUID requestId,@NotBlank @Size(max=2000) String content) {}
    public record ResolveRequest(@NotNull Resolution decision,@NotBlank @Size(max=2000) String reason) {}

    @Schema(name="ErrandWorkflowResponse")
    public record WorkflowResponse(Long errandId,String status,Stage workflowStatus,Long requesterId,Long performerId,
            long rewardPoints,PointHoldState fundingStatus,ActionResponse currentAction,Permissions permissions) {}
    public record Permissions(boolean canRequestCompletion,boolean canRequestCancellation,boolean canRespond,
            boolean canSubmitOpinion,boolean canResolveReview) {}

    @Schema(name="ErrandActionResponse",description="최초 요청 시각·48시간 기한은 재시도나 의견 제출로 바뀌지 않습니다.")
    public record ActionResponse(Long id,String requestId,ActionKind kind,ActionStatus status,Long initiatorId,
            String reason,Instant requestedAt,Instant deadlineAt,Long respondedBy,ResponseDecision responseDecision,
            String responseReason,Instant respondedAt,ReviewCause reviewCause,Long reviewRequestedBy,String reviewReason,
            Instant reviewStartedAt,Resolution resolution,String resolutionReason,Long resolvedBy,Instant resolvedAt,long opinionCount) {
        public static ActionResponse from(ErrandAction a,long count) {
            return new ActionResponse(a.getId(),a.getRequestKey(),a.getKind(),a.getStatus(),a.getInitiatorId(),a.getReason(),
                    a.getRequestedAt(),a.getDeadlineAt(),a.getRespondedBy(),a.getResponseDecision(),a.getResponseReason(),
                    a.getRespondedAt(),a.getReviewCause(),a.getReviewRequestedBy(),a.getReviewReason(),a.getReviewStartedAt(),
                    a.getResolution(),a.getResolutionReason(),a.getResolvedBy(),a.getResolvedAt(),count);
        }
    }
    @Schema(name="ErrandApplicationResponse")
    public record ApplicationResponse(Long id,Long errandId,String errandTitle,Long applicantId,String nickname,
            String avatarId,boolean applicantAvailable,ApplicationStatus status,String message,Instant createdAt,Instant updatedAt) {
        public static ApplicationResponse from(ErrandApplication a,User user) {
            return new ApplicationResponse(a.getId(), a.getErrand().getId(), a.getErrand().getTitle(), a.getApplicantId(),
                    user == null ? User.WITHDRAWN_NICKNAME : user.getNickname(),
                    user == null ? "default" : user.getAvatarId(), user != null && !user.isWithdrawn(),
                    a.getStatus(), a.getMessage(), a.getCreatedAt(), a.getUpdatedAt());
        }

        public static ApplicationResponse fromDisplay(ApplicationListRow row, ApplicantDisplay display) {
            return new ApplicationResponse(row.getId(), row.getErrandId(), row.getErrandTitle(), row.getApplicantId(),
                    display == null ? User.WITHDRAWN_NICKNAME : display.getNickname(),
                    display == null ? "default" : display.getAvatarId(), display != null && display.getWithdrawnAt() == null,
                    row.getStatus(), row.getMessage(), row.getCreatedAt(), row.getUpdatedAt());
        }
    }
    @Schema(name="ErrandRandomMatchResponse",description="newlyMatched=false면 이번 호출 전에 이미 매칭된 결과입니다.")
    public record RandomMatchResponse(Long errandId,Long performerId,String nickname,String status,Stage workflowStatus,boolean newlyMatched) {
        public static RandomMatchResponse from(Errand e,Stage stage,User performer,boolean newlyMatched) {
            return new RandomMatchResponse(e.getId(),e.getPerformerId(),
                    performer == null ? User.WITHDRAWN_NICKNAME : performer.getNickname(),e.getStatus(),stage,newlyMatched);
        }
    }
    public record OpinionResponse(Long id,Long actionId,Long authorId,String content,Instant createdAt) {
        public static OpinionResponse from(ErrandReviewOpinion o) {
            return new OpinionResponse(o.getId(),o.getAction().getId(),o.getAuthorId(),o.getContent(),o.getCreatedAt());
        }
    }
    public record ReviewCaseResponse(Long actionId,Long errandId,String title,ActionKind kind,ReviewCause cause,
            Long requesterId,Long performerId,Instant requestedAt,Instant deadlineAt,Instant reviewStartedAt) {
        public static ReviewCaseResponse from(ErrandAction a) {
            return new ReviewCaseResponse(a.getId(),a.getErrand().getId(),a.getErrand().getTitle(),a.getKind(),a.getReviewCause(),
                    a.getErrand().getRequesterId(),a.getErrand().getPerformerId(),a.getRequestedAt(),a.getDeadlineAt(),a.getReviewStartedAt());
        }
    }
    public record PageResponse<T>(List<T> content,int page,int size,long totalElements,int totalPages,boolean hasNext) {
        public static <T> PageResponse<T> of(Page<?> page,List<T> content) {
            return new PageResponse<>(content,page.getNumber(),page.getSize(),page.getTotalElements(),page.getTotalPages(),page.hasNext());
        }
    }
}
