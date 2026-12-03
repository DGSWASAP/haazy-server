package com.haazy.org.backend.notice.dto;

import com.haazy.org.backend.notice.entity.Notice;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import java.time.Instant;

public final class NoticeDto {
    private NoticeDto() {}

    // 길이 제한은 앞뒤 공백을 지운 뒤 서비스에서 검사한다. 여기서 @Size로 막으면 공백까지 길이에 들어간다.
    @Schema(name = "NoticeWriteRequest")
    public record WriteRequest(
            @NotBlank
                    @Schema(example = "12월 서버 점검 안내", maxLength = Notice.TITLE_MAX,
                            description = "앞뒤 공백을 제거한 뒤 최대 100자")
                    String title,
            @NotBlank
                    @Schema(example = "12월 5일 02:00~04:00 서버 점검이 있습니다.", maxLength = Notice.CONTENT_MAX,
                            description = "앞뒤 공백을 제거한 뒤 최대 5000자")
                    String content) {}

    @Schema(name = "NoticeSummary", description = "목록용 공지. 본문은 상세 조회에서 받습니다.")
    public record Summary(Long id, String title, Instant createdAt, Instant updatedAt) {
        public static Summary from(Notice notice) {
            return new Summary(notice.getId(), notice.getTitle(), notice.getCreatedAt(), notice.getUpdatedAt());
        }
    }

    @Schema(name = "NoticeDetail")
    public record Detail(Long id, String title, String content, Instant createdAt, Instant updatedAt) {
        public static Detail from(Notice notice) {
            return new Detail(
                    notice.getId(),
                    notice.getTitle(),
                    notice.getContent(),
                    notice.getCreatedAt(),
                    notice.getUpdatedAt());
        }
    }
}
