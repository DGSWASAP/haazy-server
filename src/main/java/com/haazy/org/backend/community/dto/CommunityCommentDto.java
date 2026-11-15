package com.haazy.org.backend.community.dto;

import com.haazy.org.backend.community.entity.CommunityComment;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class CommunityCommentDto {

    @Schema(name = "CommunityCommentRequest")
    public record Request(
            @NotBlank(message = "댓글 내용은 필수입니다.")
            @Size(max = 1000, message = "댓글은 1000자 이하로 입력해 주세요.")
            @Schema(description = "댓글 또는 대댓글 내용, 최대 1000자", example = "댓글 내용",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String content
    ) {
    }

    @Schema(name = "CommunityCommentResponse")
    public record Response(
            @Schema(description = "댓글 ID")
            Long id,
            @Schema(description = "게시글 ID")
            Long postId,
            @Schema(description = "부모 댓글 ID. null이면 최상위 댓글", nullable = true)
            Long parentId,
            @Schema(description = "작성자 사용자 ID")
            Long authorId,
            @Schema(description = "작성자 닉네임. 탈퇴한 작성자는 탈퇴한 사용자로 표시")
            String authorNickname,
            @Schema(description = "댓글 내용")
            String content,
            @Schema(description = "작성 시각")
            LocalDateTime createdAt
    ) {
        public static Response from(CommunityComment comment, String nickname) {
            return new Response(
                    comment.getId(),
                    comment.getPostId(),
                    comment.getParentId(),
                    comment.getAuthorId(),
                    nickname,
                    comment.getContent(),
                    comment.getCreatedAt()
            );
        }
    }
}
