package com.haazy.org.backend.chat.dto;

public record ChatMessageRequestDto(
        String username,
        String content
) {
}
