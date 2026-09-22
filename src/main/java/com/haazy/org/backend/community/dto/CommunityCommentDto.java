package com.haazy.org.backend.community.dto;

import com.haazy.org.backend.community.entity.CommunityComment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class CommunityCommentDto {

    public record Request(
            @NotBlank(message = "댓글 내용은 필수입니다.")
            @Size(max = 1000, message = "댓글은 1000자 이하로 입력해 주세요.")
            String content
    ) {
    }

    public record Response(
            Long id,
            Long postId,
            Long parentId,
            Long authorId,
            String content,
            LocalDateTime createdAt
    ) {
        public static Response from(CommunityComment comment) {
            return new Response(
                    comment.getId(),
                    comment.getPostId(),
                    comment.getParentId(),
                    comment.getAuthorId(),
                    comment.getContent(),
                    comment.getCreatedAt()
            );
        }
    }
}
