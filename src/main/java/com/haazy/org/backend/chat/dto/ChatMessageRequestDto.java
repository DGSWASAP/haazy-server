package com.haazy.org.backend.chat.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.util.UUID;

@Schema(description="문자 메시지. username은 호환용이며 무시합니다. 발신자는 JWT/STOMP 인증 회원 ID로 결정합니다.")
public record ChatMessageRequestDto(
        @Schema(description="호환용 이메일 필드. 발신자 지정에 사용하지 않음",deprecated=true) String username,
        @Size(max=1000) @Schema(description="공백 제외 필수, 최대 1000자") String content,
        @Schema(description="새 메시지마다 발급하는 UUID. 재전송에는 같은 값 사용. 구형 클라이언트의 생략은 허용하나 재전송 중복 방지를 보장하지 않음") UUID requestId,
        @Schema(description="원문 메시지 ID. 같은 방에서 볼 수 있는 메시지의 양의 BIGINT 십진 문자열") String replyToMessageId) {
    public ChatMessageRequestDto(String username,String content,UUID requestId) {
        this(username,content,requestId,null);
    }
    public ChatMessageRequestDto(String username,String content) {this(username,content,null);}
}
