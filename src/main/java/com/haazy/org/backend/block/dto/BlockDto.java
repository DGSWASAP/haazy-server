package com.haazy.org.backend.block.dto;

import com.haazy.org.backend.block.entity.UserBlock;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

public final class BlockDto {
    private BlockDto() {}

    @Schema(name = "BlockedUser")
    public record Response(Long userId, String nickname, String avatarId, Instant createdAt) {
        public static Response from(UserBlock block) {
            var user = block.getBlocked();
            return new Response(
                    user.getId(), user.getNickname(), user.getAvatarId(), block.getCreatedAt());
        }
    }
}
