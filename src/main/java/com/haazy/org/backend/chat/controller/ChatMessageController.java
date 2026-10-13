package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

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
     * Payload: { "username": "userA", "content": "안녕하세요" }
     */
    @MessageMapping("/chat.{chatRoomId}")
    public void sendMessage(
            @DestinationVariable Long chatRoomId,
            ChatMessageRequestDto request
    ) {
        try {
            ChatMessageResponseDto response = chatService.sendMessage(chatRoomId, request);
            messagingTemplate.convertAndSend("/topic/chat." + chatRoomId, response);
        } catch (ChatRoomNotFoundException e) {
            log.error("채팅방을 찾을 수 없습니다: {}", e.getMessage());
            messagingTemplate.convertAndSend(
                    "/topic/chat.error",
                    new ChatMessageResponseDto(null, chatRoomId, "system", "채팅방이 존재하지 않습니다", null)
            );
        }
    }

    // ── HTTP REST ─────────────────────────────────────────────────────────────

    /**
     * GET /api/chat/rooms/{chatRoomId}/messages
     * 채팅방 메시지 히스토리 조회 (입장 시 이전 대화 불러오기)
     */
    @GetMapping("/rooms/{chatRoomId}/messages")
    @ResponseBody
    public ResponseEntity<List<ChatMessageResponseDto>> getMessages(
            @PathVariable Long chatRoomId
    ) {
        return ResponseEntity.ok(chatMessageService.getMessages(chatRoomId));
    }
}
