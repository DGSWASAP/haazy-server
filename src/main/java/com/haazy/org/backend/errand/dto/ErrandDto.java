package com.haazy.org.backend.errand.dto;

import tools.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class ErrandDto {

    @Schema(hidden = true)
    private Long requesterId;

    @NotNull(message = "카테고리는 필수입니다.")
    @Positive(message = "카테고리 ID는 1 이상이어야 합니다.")
    @Schema(description = "DB에 존재하는 카테고리 ID(소수 불가)", example = "1")
    @JsonDeserialize(using = ErrandIntegerDeserializers.CategoryId.class)
    private Long categoryId;

    @NotBlank(message = "제목은 필수입니다.")
    @Size(max = 100, message = "제목은 100자 이하여야 합니다.")
    @Schema(description = "일 제목(1~100자)", example = "편의점에서 물 사다 주세요")
    private String title;

    @Schema(description = "일 상세 내용(선택)", example = "기숙사 입구에서 받을게요.")
    private String content;

    @NotNull(message = "보상금은 필수입니다.")
    @Min(value = 0, message = "보상금은 0 이상이어야 합니다.")
    @Schema(description = "보상 포인트(P, 0 이상 정수, 소수 불가). 등록 시 사용 가능 포인트에서 보관", example = "2000")
    @JsonDeserialize(using = ErrandIntegerDeserializers.Price.class)
    private Integer price;
}
