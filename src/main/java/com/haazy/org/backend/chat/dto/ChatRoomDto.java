package com.haazy.org.backend.chat.dto;

import com.haazy.org.backend.chat.entity.ChatRoom;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.Set;

public class ChatRoomDto {

    /** 채팅방 생성 요청 */
    public record CreateRequest(
            @NotBlank(message = "채팅방 이름은 필수입니다.")
            @Size(max = 100, message = "채팅방 이름은 100자 이하여야 합니다.")
            String name,
            Set<String> participants  // 참여자 email 목록 (1:1이면 상대방 1명)
    ) {}

    /** 채팅방 응답 */
    public record Response(
            Long id,
            String name,
            Set<String> participants,
            LocalDateTime createdAt
    ) {
        public static Response fromEntity(ChatRoom chatRoom) {
            return new Response(
                    chatRoom.getId(),
                    chatRoom.getName(),
                    chatRoom.getParticipants(),
                    chatRoom.getCreatedAt()
            );
        }
    }
}
