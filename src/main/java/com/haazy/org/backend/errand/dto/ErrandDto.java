package com.haazy.org.backend.errand.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.haazy.org.backend.common.BoardLimits;
import tools.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.groups.Default;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class ErrandDto {

    public interface Create extends Default {
    }

    @Schema(hidden = true)
    private Long requesterId;

    @NotNull(groups = Create.class, message = "카테고리는 필수입니다.")
    @Positive(message = "카테고리 ID는 1 이상이어야 합니다.")
    @Schema(description = "DB에 존재하는 카테고리 ID(소수 불가)", example = "1")
    @JsonDeserialize(using = ErrandIntegerDeserializers.CategoryId.class)
    @JsonSetter(nulls = Nulls.FAIL)
    private Long categoryId;

    @NotBlank(groups = Create.class, message = "제목은 필수입니다.")
    @Pattern(regexp = "(?sU).*\\S.*", message = "제목은 공백일 수 없습니다.")
    @Size(max = 100, message = "제목은 100자 이하여야 합니다.")
    @Schema(description = "일 제목(1~100자)", example = "편의점에서 물 사다 주세요")
    @JsonSetter(nulls = Nulls.FAIL)
    private String title;

    @Size(max = BoardLimits.MAX_CONTENT_LENGTH, message = "내용은 10,000자 이하여야 합니다.")
    @Schema(description = "일 상세 내용(최대 10,000자). 수정 시 생략 또는 null이면 유지, 빈 문자열이면 비움", example = "기숙사 입구에서 받을게요.")
    private String content;

    @JsonIgnore
    @Schema(hidden = true)
    private boolean contentPresent;

    @JsonSetter("content")
    public void setContent(String content) {
        this.content = content;
        this.contentPresent = true;
    }

    @NotNull(groups = Create.class, message = "보상금은 필수입니다.")
    @Min(value = 0, message = "보상금은 0 이상이어야 합니다.")
    @Schema(description = "보상 포인트(P, 0 이상 정수, 소수 불가). 등록 시 사용 가능 포인트에서 보관", example = "2000")
    @JsonDeserialize(using = ErrandIntegerDeserializers.Price.class)
    @JsonSetter(nulls = Nulls.FAIL)
    private Integer price;
}
