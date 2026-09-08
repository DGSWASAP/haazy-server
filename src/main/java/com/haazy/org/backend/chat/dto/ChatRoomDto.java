package com.haazy.org.backend.chat.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ChatRoomDto(
        Long id,
        LocalDateTime createdAt
) {
    public record ChatRoomListResponse(List<ChatRoomDto> rooms) {
    }
}
