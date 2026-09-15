package com.haazy.org.backend.chat.dto;

import com.haazy.org.backend.chat.entity.ChatMessage;
import java.time.LocalDateTime;

public record ChatMessageResponseDto(
        Long id,
        Long chatRoomId,
        String username,
        String content,
        LocalDateTime createdAt
) {
    public static ChatMessageResponseDto fromEntity(ChatMessage message) {
        return new ChatMessageResponseDto(
                message.getId(),
                message.getChatRoomId(),
                message.getSender(),
                message.getContent(),
                message.getCreatedAt()
        );
    }
}
