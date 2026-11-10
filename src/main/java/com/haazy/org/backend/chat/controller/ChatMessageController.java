package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.exception.BusinessException;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.security.Principal;
import java.util.List;

@Slf4j
@Controller
@RequestMapping("/api/chat")
@RequiredArgsConstructor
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
        if (principal == null) {
            throw new org.springframework.messaging.MessagingException("로그인이 필요합니다.");
        }
        // JWT에서 추출한 email을 sender로 사용 (body의 username 무시)
        String sender = principal.getName();
        ChatMessageRequestDto secureRequest = new ChatMessageRequestDto(sender, request == null ? null : request.content());
        try {
            ChatMessageResponseDto response = chatService.sendMessage(chatRoomId, secureRequest);
            messagingTemplate.convertAndSend("/topic/chat." + chatRoomId, response);
        } catch (ChatRoomNotFoundException e) {
            log.error("채팅방을 찾을 수 없습니다: {}", e.getMessage());
            sendError(sender, chatRoomId, "채팅방이 존재하지 않습니다");
        } catch (BusinessException e) {
            // 빈 메시지/길이 초과 등. 예외를 그대로 던지면 STOMP 처리 스레드에서 스택 트레이스만 남고 클라이언트는 알 수 없다.
            log.warn("채팅 메시지 거부: room={}, sender={}, code={}", chatRoomId, sender, e.getErrorCode().getCode());
            sendError(sender, chatRoomId, e.getErrorCode().getMessage());
        }
    }

    /**
     * 오류 알림.
     * - /user/queue/chat.error : 발신자 본인에게만 전달 (권장)
     * - /topic/chat.error      : 기존 클라이언트 호환용 전체 방송. 프론트가 위 경로로 옮겨 가면 제거한다.
     */
    private void sendError(String sender, Long chatRoomId, String message) {
        ChatMessageResponseDto dto = new ChatMessageResponseDto(null, chatRoomId, "system", message, null);
        messagingTemplate.convertAndSendToUser(sender, "/queue/chat.error", dto);
        messagingTemplate.convertAndSend("/topic/chat.error", dto);
    }

    // ── HTTP REST ─────────────────────────────────────────────────────────────

    /**
     * GET /api/chat/rooms/{chatRoomId}/messages
     * 채팅방 메시지 히스토리 조회 (입장 시 이전 대화 불러오기)
     * 본인이 참여 중인 방의 메시지만 조회 가능
     *
     * 선택 파라미터: limit(기본 500, 최대 1000), beforeId(이 id보다 오래된 메시지만 — 이전 페이지 로딩용).
     * 응답은 항상 시간 오름차순이며, 다음(더 과거) 페이지는 응답의 첫 번째 id를 beforeId로 요청한다.
     */
    @GetMapping("/rooms/{chatRoomId}/messages")
    @ResponseBody
    public ResponseEntity<List<ChatMessageResponseDto>> getMessages(
            @AuthenticationPrincipal com.haazy.org.backend.security.JwtPrincipal principal,
            @PathVariable Long chatRoomId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Long beforeId
    ) {
        return ResponseEntity.ok(chatMessageService.getMessages(chatRoomId, principal.email(), limit, beforeId));
    }
}

