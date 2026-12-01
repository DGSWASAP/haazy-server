package com.haazy.org.backend.notice.dto;

import com.haazy.org.backend.notice.entity.Notice;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class NoticeDto {
    private NoticeDto() {}

    @Schema(name = "NoticeWriteRequest")
    public record WriteRequest(
            @NotBlank @Size(max = Notice.TITLE_MAX) @Schema(example = "12월 서버 점검 안내") String title,
            @NotBlank @Size(max = Notice.CONTENT_MAX) @Schema(example = "12월 5일 02:00~04:00 서버 점검이 있습니다.")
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
