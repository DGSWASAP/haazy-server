package com.haazy.org.backend.chat.dto;

import com.haazy.org.backend.chat.entity.ChatRoom;

import java.time.LocalDateTime;
import java.util.Set;

public class ChatRoomDto {

    /** 채팅방 생성 요청 */
    public record CreateRequest(
            String name,
            Set<String> participants  // 참여자 username 목록 (1:1이면 2명)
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
