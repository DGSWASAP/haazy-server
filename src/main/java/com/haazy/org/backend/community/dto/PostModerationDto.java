package com.haazy.org.backend.community.dto;

import com.haazy.org.backend.community.entity.PostModeration;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PostModerationDto {
    private PostModerationDto() {}

    public record Hide(@NotNull UUID requestId, @NotBlank @Size(max = 100) String rule,
                       @NotBlank @Size(max = 1000) String reason) {}

    public record Restore(@NotBlank @Size(max = 1000) String reason) {}

    public record Notice(Long id, Long postId, String rule, String reason, Instant createdAt,
                         Instant restoredAt, String restoreReason) {
        public static Notice from(PostModeration action) {
            return new Notice(action.getId(), action.getPostId(), action.getRule(), action.getReason(),
                    action.getCreatedAt(), action.getRestoredAt(), action.getRestoreReason());
        }
    }

    public record Review(Notice notice, Long hiddenBy, Long restoredBy, boolean canRestore) {}

    public record PostReview(String title, String content, boolean hidden, List<Long> photoIds) {}
}
