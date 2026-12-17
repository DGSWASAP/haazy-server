package com.haazy.org.backend.errand.dto;

import com.haazy.org.backend.errand.entity.Errand;

import java.time.LocalDateTime;
import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;

public record ErrandListResponseDto(
        Long id,
        Long requesterId,
        boolean authorWithdrawn,
        Long performerId,
        Long categoryId,
        String title,
        String content,
        Integer price,
        @Schema(description = "일 상태. 신규 등록 시 MATCHING이며 이 상태에서만 수정·삭제 가능합니다.", example = "MATCHING")
        String status,
        LocalDateTime createdAt,
        @Schema(description = "생성 시각·ID 오름차순의 활성 사진. 첨부가 없으면 빈 배열이며 바이너리는 포함하지 않습니다.")
        List<ErrandPhotoDto.Response> photos
) {

    public static ErrandListResponseDto from(Errand errand, boolean authorWithdrawn, List<ErrandPhotoDto.Response> photos) {
        return new ErrandListResponseDto(
                errand.getId(),
                errand.getRequesterId(),
                authorWithdrawn,
                errand.getPerformerId(),
                errand.getCategoryId(),
                errand.getTitle(),
                errand.getContent(),
                errand.getPrice(),
                errand.getStatus(),
                errand.getCreatedAt(),
                List.copyOf(photos)
        );
    }
}
