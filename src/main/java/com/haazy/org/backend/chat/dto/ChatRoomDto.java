package com.haazy.org.backend.chat.dto;

import com.haazy.org.backend.chat.entity.ChatRoom;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.Set;

public class ChatRoomDto {

    /**
     * 방 이름 허용 규칙: 제어 문자(Cc), HTML 태그 문자(&lt; &gt;), 텍스트 방향 조작 문자를 허용하지 않는다.
     * (이모지 결합에 쓰이는 ZWJ 등 일반 서식 문자는 허용)
     */
    public static final String NAME_REGEX = "^[^\\p{Cc}<>\\u202A-\\u202E\\u2066-\\u2069]+$";
    public static final java.util.regex.Pattern NAME_PATTERN = java.util.regex.Pattern.compile(NAME_REGEX);

    /** 채팅방 생성 요청 */
    public record CreateRequest(
            @NotBlank(message = "채팅방 이름은 필수입니다.")
            @Size(max = 100, message = "채팅방 이름은 100자 이하여야 합니다.")
            @Pattern(regexp = NAME_REGEX, message = "채팅방 이름에 사용할 수 없는 문자가 포함되어 있습니다.")
            String name,
            Set<@Size(max = 254, message = "이메일은 254자 이하여야 합니다.") String> participants  // 참여자 email 목록 (1:1이면 상대방 1명)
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
