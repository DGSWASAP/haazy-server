package com.haazy.org.backend.errand.dto;

import com.haazy.org.backend.errand.entity.Errand;

import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;

public record ErrandListResponseDto(
        Long id,
        Long requesterId,
        Long performerId,
        Long categoryId,
        String title,
        String content,
        Integer price,
        @Schema(description = "일 상태. 신규 등록 시 MATCHING이며 이 상태에서만 수정·삭제 가능합니다.", example = "MATCHING")
        String status,
        LocalDateTime createdAt
) {

    public static ErrandListResponseDto from(Errand errand) {
        return new ErrandListResponseDto(
                errand.getId(),
                errand.getRequesterId(),
                errand.getPerformerId(),
                errand.getCategoryId(),
                errand.getTitle(),
                errand.getContent(),
                errand.getPrice(),
                errand.getStatus(),
                errand.getCreatedAt()
        );
    }
}
