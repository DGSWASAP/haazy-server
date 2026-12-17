package com.haazy.org.backend.community.dto;

import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.common.BoardLimits;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public class CommunityPostDto {

    @Schema(name = "CommunityPostCreateRequest")
    public record CreateRequest(
            @NotNull(message = "카테고리 ID는 필수입니다.")
            @Positive(message = "카테고리 ID는 1 이상이어야 합니다.")
            @Schema(description = "게시글 카테고리 ID", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
            Long categoryId,
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
            @Schema(description = "게시글 제목, 최대 100자", example = "테스트", requiredMode = Schema.RequiredMode.REQUIRED)
            String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = BoardLimits.MAX_CONTENT_LENGTH, message = "내용은 10,000자 이하여야 합니다.")
            @Schema(description = "게시글 내용", example = "테스트1", requiredMode = Schema.RequiredMode.REQUIRED)
            String content
    ) {}

    @Schema(name = "CommunityPostUpdateRequest")
    public record UpdateRequest(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
            @Schema(description = "수정할 제목, 최대 100자", example = "수정한 제목", requiredMode = Schema.RequiredMode.REQUIRED)
            String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = BoardLimits.MAX_CONTENT_LENGTH, message = "내용은 10,000자 이하여야 합니다.")
            @Schema(description = "수정할 내용", example = "수정한 내용", requiredMode = Schema.RequiredMode.REQUIRED)
            String content
    ) {}

    @Schema(name = "CommunityPostResponse")
    public record Response(
            @Schema(description = "게시글 ID")
            Long id,
            @Schema(description = "작성자 사용자 ID")
            Long authorId,
            @Schema(description = "작성자 닉네임. 탈퇴한 작성자는 탈퇴한 회원으로 표시")
            String authorNickname,
            boolean authorWithdrawn,
            @Schema(description = "카테고리 ID")
            Long categoryId,
            @Schema(description = "제목")
            String title,
            @Schema(description = "내용")
            String content,
            @Schema(description = "작성 시각")
            LocalDateTime createdAt,
            @Schema(description = "선택 순서의 사진 상대 경로. 조회 시 Bearer 인증 필요")
            List<String> imageUrls
    ) {
        public static Response from(CommunityPost post, String nickname) {
            return from(post, nickname, List.of());
        }

        public static Response from(CommunityPost post, String nickname, List<String> imageUrls) {
            return from(post, nickname, imageUrls, false);
        }

        public static Response from(CommunityPost post, String nickname, List<String> imageUrls, boolean withdrawn) {
            return new Response(post.getId(), post.getAuthorId(),
                    withdrawn ? "탈퇴한 회원" : nickname, withdrawn, post.getCategoryId(), post.getTitle(),
                    post.getContent(), post.getCreatedAt(), List.copyOf(imageUrls));
        }
    }
}
