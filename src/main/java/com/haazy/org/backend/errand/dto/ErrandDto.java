package com.haazy.org.backend.errand.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class ErrandDto {

    private Long requesterId;

    @NotNull(message = "카테고리는 필수입니다.")
    private Long categoryId;

    @NotBlank(message = "제목은 필수입니다.")
    private String title;

    private String content;

    @NotNull(message = "보상금은 필수입니다.")
    @Min(value = 0, message = "보상금은 0 이상이어야 합니다.")
    private Integer price;
}
