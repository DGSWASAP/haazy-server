package com.haazy.org.backend.community.dto;

import com.haazy.org.backend.community.entity.CommunityPost;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class CommunityPostDto {

    public record CreateRequest(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 150, message = "제목은 150자 이하로 입력해 주세요.")
            String title,
            @NotBlank(message = "내용은 필수입니다.")
            String content
    ) {}

    public record UpdateRequest(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 150, message = "제목은 150자 이하로 입력해 주세요.")
            String title,
            @NotBlank(message = "내용은 필수입니다.")
            String content
    ) {}

    public record Response(
            Long id,
            Long authorId,
            String title,
            String content,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public static Response from(CommunityPost post) {
            return new Response(post.getId(), post.getAuthorId(), post.getTitle(), post.getContent(),
                    post.getCreatedAt(), post.getUpdatedAt());
        }
    }
}
