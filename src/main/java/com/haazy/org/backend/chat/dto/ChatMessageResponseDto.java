package com.haazy.org.backend.chat.dto;

import java.time.LocalDateTime;

public record ChatMessageResponseDto(
        Long id,
        Long chatRoomId,
        String username,
        String content,
        LocalDateTime createdAt
) {
    public static ChatMessageResponseDto fromEntity(Long chatRoomId, String username, String content, LocalDateTime createdAt) {
        return new ChatMessageResponseDto(null, chatRoomId, username, content, createdAt);
    }
}
