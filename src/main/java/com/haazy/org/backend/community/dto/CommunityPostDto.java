package com.haazy.org.backend.community.dto;

import com.haazy.org.backend.community.entity.CommunityPost;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class CommunityPostDto {

    public record CreateRequest(
            @NotNull(message = "작성자 ID는 필수입니다.")
            @Positive(message = "작성자 ID는 1 이상이어야 합니다.")
            Long authorId,
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 150, message = "제목은 150자 이하로 입력해 주세요.")
            String title,
            @NotBlank(message = "내용은 필수입니다.")
            String content
    ) {}

    public record UpdateRequest(
            @NotNull(message = "작성자 ID는 필수입니다.")
            @Positive(message = "작성자 ID는 1 이상이어야 합니다.")
            Long authorId,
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
