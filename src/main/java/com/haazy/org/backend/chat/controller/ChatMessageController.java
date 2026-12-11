package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.chat.dto.ChatSyncDto;
import com.haazy.org.backend.chat.security.StompUser;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;
import java.util.List;

@Slf4j
@Controller
@RequestMapping(value="/api/chat",produces="application/json")
@RequiredArgsConstructor
@Tag(name="채팅",description="REST 이력과 STOMP 연결. 새 앱은 커서 동기화 API 사용")
@SecurityRequirement(name="bearerAuth")
public class ChatMessageController {

    private final ChatService chatService;
    private final ChatMessageService chatMessageService;
    private final SimpMessagingTemplate messagingTemplate;

    // ── STOMP ────────────────────────────────────────────────────────────────

    /**
     * STOMP 메시지 전송
     * 클라이언트: /app/chat.{chatRoomId} 로 SEND
     * 구독:       /topic/chat.{chatRoomId}
     *
     * sender는 STOMP 세션의 Principal(JWT)에서 추출하므로 위조 불가.
     * Payload: { "content": "안녕하세요" } — username 필드는 무시됨
     */
    @MessageMapping("/chat.{chatRoomId}")
    public void sendMessage(
            @DestinationVariable Long chatRoomId,
            ChatMessageRequestDto request,
            Principal principal          // STOMP CONNECT 시 설정된 인증 주체
    ) {
        // 로그인하지 않은 세션은 인터셉터에서 차단되지만, 방어적으로 한 번 더 확인한다.
        if (!(principal instanceof StompUser sender)) {
            throw new org.springframework.messaging.MessagingException("로그인이 필요합니다.");
        }
        try {
            var response=chatService.sendMessage(chatRoomId,sender.id(),request);
            messagingTemplate.convertAndSendToUser(sender.getName(),"/queue/chat.acks",response);
        } catch (BusinessException e) {
            messagingTemplate.convertAndSendToUser(sender.getName(),"/queue/chat.errors",
                    new ChatSyncDto.DeliveryError(e.getErrorCode().getCode(),e.getErrorCode().getMessage(),chatRoomId,request==null?null:request.requestId()));
            messagingTemplate.convertAndSendToUser(sender.getName(),"/queue/chat.error",
                    ChatMessageResponseDto.systemNotice(chatRoomId,e.getErrorCode().getMessage()));
        }
    }

    @MessageExceptionHandler
    public void invalidMessage(Exception exception,Principal principal) {
        if(principal instanceof StompUser sender) {
            ErrorCode code=exception instanceof org.springframework.messaging.converter.MessageConversionException
                    ? ErrorCode.VALIDATION_FAILED:ErrorCode.INTERNAL_SERVER_ERROR;
            log.warn("Chat frame failed for userId {}: {}",sender.id(),exception.getClass().getSimpleName());
            messagingTemplate.convertAndSendToUser(sender.getName(),"/queue/chat.errors",
                    new ChatSyncDto.DeliveryError(code.getCode(),code.getMessage(),null,null));
        }
    }

    // ── HTTP REST ─────────────────────────────────────────────────────────────

    /**
     * GET /api/chat/rooms/{chatRoomId}/messages
     * 채팅방 메시지 히스토리 조회 (입장 시 이전 대화 불러오기)
     * 본인이 참여 중인 방의 메시지만 조회 가능
     */
    @GetMapping("/rooms/{chatRoomId}/messages")
    @ResponseBody
    @Operation(summary="구버전 메시지 페이지 배열 조회",description="참여자만 조회합니다. limit 기본 500·최대 1000, beforeId 이전 메시지를 ID 오름차순 배열로 반환합니다. username은 빈 호환 문자열입니다. 표시에는 senderNickname을 사용하고 senderId를 본인 ID와 비교합니다. 새 앱은 /messages/sync의 ID 커서와 최대 100개 페이지를 사용합니다. 읽음은 별도 PUT /read로 확정합니다.")
    public ResponseEntity<List<ChatMessageResponseDto>> getMessages(
            @AuthenticationPrincipal com.haazy.org.backend.security.JwtPrincipal principal,
            @PathVariable @Positive Long chatRoomId,
            @RequestParam(required=false) Integer limit,@RequestParam(required=false) Long beforeId
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(chatMessageService.getMessages(chatRoomId, principal.id(),limit,beforeId));
    }
}

