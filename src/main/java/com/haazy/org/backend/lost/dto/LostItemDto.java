package com.haazy.org.backend.lost.dto;

import com.haazy.org.backend.lost.entity.LostItem;
import com.haazy.org.backend.common.BoardLimits;
import com.haazy.org.backend.lost.entity.LostItemStatus;
import com.haazy.org.backend.lost.entity.LostItemType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public final class LostItemDto {

    private LostItemDto() {
    }

    @Schema(name = "LostCategoryResponse")
    public record CategoryResponse(
            @Schema(description = "게시글 작성 시 사용하는 카테고리 ID", example = "9")
            Long id,
            @Schema(description = "카테고리 이름", example = "전자기기")
            String name
    ) {
    }

    @Schema(name = "LostItemCreateRequest")
    public record CreateRequest(
            @NotNull
            @Schema(description = "게시글 유형", example = "LOST", requiredMode = Schema.RequiredMode.REQUIRED)
            LostItemType type,
            @NotNull @Positive
            @Schema(description = "분실물 카테고리 조회 API에서 받은 ID", example = "9",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            Long categoryId,
            @NotBlank @Size(max = 100)
            @Schema(description = "제목", example = "검은색 지갑을 잃어버렸어요", requiredMode = Schema.RequiredMode.REQUIRED)
            String title,
            @NotBlank @Size(max = BoardLimits.MAX_CONTENT_LENGTH)
            @Schema(description = "상세 내용", example = "학생증이 들어 있는 검은색 지갑입니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            String content,
            @NotBlank @Size(max = 255)
            @Schema(description = "발생 장소", example = "본관 1층", requiredMode = Schema.RequiredMode.REQUIRED)
            String location,
            @NotNull @PastOrPresent
            @Schema(description = "발생 날짜", example = "2026-10-13", requiredMode = Schema.RequiredMode.REQUIRED)
            LocalDate occurredDate,
            @Schema(description = "발생 시간", example = "15:30:00")
            LocalTime occurredTime,
            @Size(max = 1000)
            @Schema(description = "물건의 특징", example = "모서리에 작은 흠집이 있습니다.")
            String characteristics
    ) {
    }

    @Schema(name = "LostItemUpdateRequest")
    public record UpdateRequest(
            @NotNull
            @Schema(description = "게시글 유형", example = "LOST", requiredMode = Schema.RequiredMode.REQUIRED)
            LostItemType type,
            @NotNull @Positive
            @Schema(description = "분실물 카테고리 조회 API에서 받은 ID", example = "9",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            Long categoryId,
            @NotBlank @Size(max = 100)
            @Schema(description = "제목", example = "검은색 지갑을 찾습니다", requiredMode = Schema.RequiredMode.REQUIRED)
            String title,
            @NotBlank @Size(max = BoardLimits.MAX_CONTENT_LENGTH)
            @Schema(description = "상세 내용", example = "본관에서 분실했습니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            String content,
            @NotBlank @Size(max = 255)
            @Schema(description = "발생 장소", example = "본관 1층", requiredMode = Schema.RequiredMode.REQUIRED)
            String location,
            @NotNull @PastOrPresent
            @Schema(description = "발생 날짜", example = "2026-10-13", requiredMode = Schema.RequiredMode.REQUIRED)
            LocalDate occurredDate,
            @Schema(description = "발생 시간. 생략 또는 null이면 기존 값이 지워집니다.", example = "15:30:00")
            LocalTime occurredTime,
            @Size(max = 1000)
            @Schema(description = "물건의 특징. 생략, null 또는 공백만 입력하면 기존 값이 지워집니다.", example = "모서리에 작은 흠집이 있습니다.")
            String characteristics
    ) {
    }

    @Schema(name = "LostItemResponse")
    public record Response(
            Long id,
            Long authorId,
            boolean authorWithdrawn,
            Long categoryId,
            LostItemType type,
            LostItemStatus status,
            String title,
            String content,
            String location,
            LocalDate occurredDate,
            LocalTime occurredTime,
            String characteristics,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            @Schema(description = "최초 완료 시각. 미완료 또는 과거 기록에 시각이 없으면 null") LocalDateTime completedAt,
            @Schema(description = "COMPLETED인 LOST는 찾았어요, FOUND는 반환 완료") String statusLabel,
            List<LostItemPhotoDto.Response> photos
    ) {
        public static Response from(LostItem item, boolean authorWithdrawn, List<LostItemPhotoDto.Response> photos) {
            return new Response(
                    item.getId(), item.getAuthorId(), authorWithdrawn, item.getCategoryId(), item.getType(), item.getStatus(),
                    item.getTitle(), item.getContent(), item.getLocation(), item.getOccurredDate(),
                    item.getOccurredTime(), item.getCharacteristics(), item.getCreatedAt(), item.getUpdatedAt(),
                    item.getCompletedAt(), item.getStatus().labelFor(item.getType()), List.copyOf(photos)
            );
        }
    }
}
