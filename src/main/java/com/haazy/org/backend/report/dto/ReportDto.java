package com.haazy.org.backend.report.dto;

import com.haazy.org.backend.report.entity.Report;
import com.haazy.org.backend.report.entity.Report.Status;
import com.haazy.org.backend.report.entity.Report.TargetType;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.user.entity.User;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.*;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public final class ReportDto {
    private ReportDto() {}

    @Schema(name = "ReportCreateRequest")
    public record CreateRequest(
            @NotNull UUID requestId,
            @NotNull TargetType targetType,
            @NotNull @Positive @JsonDeserialize(using = TargetIdDeserializer.class) Long targetId,
            @NotBlank @Size(max = 1000) String reason) {}

    @Schema(name = "ReportProcessRequest")
    public record ProcessRequest(
            @NotNull @Schema(allowableValues = {"RESOLVED", "DISMISSED"}) Status status,
            @Size(max = 1000) String resolutionNote) {}

    @Schema(name = "ReportResponse")
    public record Response(
            Long id,
            TargetType targetType,
            Long targetId,
            Long containerId,
            String reason,
            Status status,
            Instant createdAt,
            Instant processedAt) {
        public static Response from(Report report) {
            return new Response(
                    report.getId(),
                    report.getTargetType(),
                    report.getTargetId(),
                    report.getContainerId(),
                    report.getReason(),
                    report.getStatus(),
                    report.getCreatedAt(),
                    report.getProcessedAt());
        }
    }

    public record ReportProfile(Long id, String nickname, String avatarId) {
        public static ReportProfile from(User user) {
            return new ReportProfile(user.getId(), user.getNickname(), user.getAvatarId());
        }
    }

    public record ReportMessage(Long id, ChatMessage.Kind kind, String content,
                                LocalDateTime createdAt, ReportProfile sender, boolean photoAvailable) {
        public static ReportMessage from(ChatMessageResponseDto message) {
            return new ReportMessage(message.id(), message.kind(), message.content(), message.createdAt(),
                    message.senderAvailable() ? new ReportProfile(message.senderId(),
                            message.senderNickname(), message.senderAvatarId()) : null,
                    message.photo() != null && message.photo().deletedAt() == null);
        }
    }

    @Schema(name = "AdminReportSummary")
    public record AdminSummary(
            Response report,
            Long reporterId,
            Long targetAuthorId,
            Long processedBy,
            String resolutionNote,
            ReportProfile reporter, ReportProfile targetAuthor, ReportProfile processor) {
        public static AdminSummary from(Report report, Map<Long, ReportProfile> profiles) {
            return new AdminSummary(
                    Response.from(report),
                    report.getReporterId(),
                    report.getTargetAuthorId(),
                    report.getProcessedBy(),
                    report.getResolutionNote(),
                    profiles.get(report.getReporterId()),
                    profiles.get(report.getTargetAuthorId()),
                    profiles.get(report.getProcessedBy()));
        }
    }

    @Schema(name = "ReportTargetPreview")
    public record TargetPreview(boolean available, String title, String text) {}

    @Schema(name = "AdminReportDetail")
    public record AdminDetail(AdminSummary summary, TargetPreview target) {}

    public static final class TargetIdDeserializer extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return context.reportInputMismatch(Long.class, "신고 대상 ID는 JSON 정수여야 합니다.");
            }
            return parser.getLongValue();
        }
    }
}
