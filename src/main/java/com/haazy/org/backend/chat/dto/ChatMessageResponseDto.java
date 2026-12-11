package com.haazy.org.backend.chat.dto;

import com.haazy.org.backend.chat.entity.ChatMessage;
import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;
import com.haazy.org.backend.user.entity.User;

public record ChatMessageResponseDto(
        Long id,
        Long chatRoomId,
        @Schema(description="호환용 문자열. 일반 메시지는 빈 문자열, 시스템 알림은 system. 표시에는 senderNickname, 본인 판별에는 senderId 사용",deprecated=true) String username,
        String content,
        LocalDateTime createdAt,
        @Schema(description="발신 회원의 숫자 ID. 본인 판별은 /api/users/me.id와 비교. 식별 불가 과거 메시지는 null") Long senderId,
        String senderNickname,String senderAvatarId,boolean senderAvailable,
        @Schema(description="재전송에 사용한 UUID. 구버전 메시지는 null") String requestId,
        ChatMessage.Kind kind,
        @Schema(description="같은 메시지는 큰 revision을 우선 반영. 사진 삭제 전 이벤트가 늦게 도착해도 복원하지 않음") long revision,
        ChatSyncDto.Photo photo
) {
    public static ChatMessageResponseDto systemNotice(Long roomId,String content) {
        return new ChatMessageResponseDto(null,roomId,"system",content,null,null,"system","default",false,null,ChatMessage.Kind.TEXT,0,null);
    }
    public static ChatMessageResponseDto fromEntity(ChatMessage message,User user,ChatSyncDto.Photo photo) {
        boolean available = user != null && !user.isWithdrawn();
        String nickname = available ? user.getNickname() : message.getSenderId() == null
                ? "발신자 정보 없음" : User.WITHDRAWN_NICKNAME;
        return new ChatMessageResponseDto(
                message.getId(),
                message.getChatRoomId(),
                "",
                message.getContent(),
                message.getCreatedAt(),message.getSenderId(),nickname,
                available ? user.getAvatarId() : "default",available,message.getRequestId(),message.getKind(),message.getRevision(),photo
        );
    }
}
