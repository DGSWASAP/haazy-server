package com.haazy.org.backend.community.dto;

import com.haazy.org.backend.community.entity.CommunityPost;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class CommunityPostDto {

    public record CreateRequest(
            @NotNull(message = "카테고리 ID는 필수입니다.")
            @Positive(message = "카테고리 ID는 1 이상이어야 합니다.")
            Long categoryId,
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
            String title,
            @NotBlank(message = "내용은 필수입니다.")
            String content
    ) {}

    public record UpdateRequest(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
            String title,
            @NotBlank(message = "내용은 필수입니다.")
            String content
    ) {}

    public record Response(
            Long id,
            Long authorId,
            Long categoryId,
            String title,
            String content,
            LocalDateTime createdAt
    ) {
        public static Response from(CommunityPost post) {
            return new Response(post.getId(), post.getAuthorId(), post.getCategoryId(), post.getTitle(),
                    post.getContent(), post.getCreatedAt());
        }
    }
}
