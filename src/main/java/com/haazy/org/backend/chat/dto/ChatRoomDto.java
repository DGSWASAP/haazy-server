package com.haazy.org.backend.chat.dto;

import com.haazy.org.backend.chat.entity.ChatRoom;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;

public class ChatRoomDto {
    public static final String NAME_REGEX="^[^\\p{Cc}<>\\u202A-\\u202E\\u2066-\\u2069]+$";
    public static final java.util.regex.Pattern NAME_PATTERN=java.util.regex.Pattern.compile(NAME_REGEX);

    /** 채팅방 생성 요청 */
    public record CreateRequest(
            @NotBlank(message = "채팅방 이름은 필수입니다.")
            @Size(max = 100, message = "채팅방 이름은 100자 이하여야 합니다.")
            @jakarta.validation.constraints.Pattern(regexp=NAME_REGEX,message="채팅방 이름에 사용할 수 없는 문자가 포함되어 있습니다.")
            String name,
            @Size(max=20) @Schema(description="호환용 이메일 목록. 새 1:1 대화는 recipientId API, 게시글 문의는 문의방 API 사용")
            Set<@NotBlank @Size(max=254) String> participants
    ) {}

    public record CreateByIdsRequest(
            @NotBlank @Size(max=100) @jakarta.validation.constraints.Pattern(regexp=NAME_REGEX) String name,
            @jakarta.validation.constraints.NotEmpty @Size(max=19)
            Set<@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive Long> participantIds) {}

    public record Candidate(Long id, String nickname, String avatarId) {}

    /** 채팅방 응답 */
    public record Response(
            Long id,
            String name,
            @Schema(description="호환용 참여자 식별자. 탈퇴 회원은 익명화됩니다. 표시·본인 판별은 members와 participantIds 사용",deprecated=true) Set<String> participants,
            LocalDateTime createdAt,
            Set<Long> participantIds,List<ChatSyncDto.Member> members,
            ChatRoom.Kind kind,Long contextId,long lastMessageId,ChatMessageResponseDto lastMessage,
            long unreadCount,long lastReadMessageId,boolean canInvite
    ) {
        @Schema(description = "사진 묶음과 캡션을 하나의 메시지로 보낼 수 있음")
        public boolean isAlbumSupported() { return true; }

        @Schema(description = "글과 사진 캡션의 답장 원문 ID 저장 지원")
        public boolean isReplyReferenceSupported() { return true; }

        @Schema(description = "클라이언트의 삭제 기한 표시를 보정하는 서버 시각, Unix 밀리초")
        public long getServerTimeMs() { return System.currentTimeMillis(); }
    }
}
