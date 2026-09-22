package com.haazy.org.backend.errand.dto;

import com.haazy.org.backend.errand.entity.Errand;

import java.time.LocalDateTime;

public record ErrandListResponseDto(
        Long id,
        Long requesterId,
        Long performerId,
        Long categoryId,
        String title,
        String content,
        Integer price,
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
