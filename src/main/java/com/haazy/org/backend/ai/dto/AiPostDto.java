package com.haazy.org.backend.ai.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public final class AiPostDto {
    private AiPostDto() {}

    public enum PostType {
        COMMUNITY, LOST, FOUND, ERRAND
    }

    @Schema(name = "AiPostDraftResponse", description = "사용자가 확인·수정할 게시글 초안. 자동으로 게시되지 않습니다.")
    public record DraftResponse(
            @Schema(description = "제목, 최대 100자") String title,
            @Schema(description = "본문, 최대 2000자") String content
    ) {}
}
