package com.haazy.org.backend.chat.controller;

<<<<<<< Updated upstream
public class ChatMessageController {
=======
import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatMessageController {

    private final ChatService chatService;
    private final SimpMessagingTemplate messagingTemplate;

    @MessageMapping("/chat.{chatRoomId}")
    public void sendMessage(
            @DestinationVariable Long chatRoomId,
            ChatMessageRequestDto request
    ) {
        try {
            ChatMessageResponseDto response = chatService.sendMessage(chatRoomId, request);
            messagingTemplate.convertAndSend("/topic/chat." + chatRoomId, response);
        } catch (ChatRoomNotFoundException e) {
            log.error("Failed to send message: {}", e.getMessage());
            // 채팅방이 없을 경우 오류 메시지 전송
            messagingTemplate.convertAndSend("/topic/chat.error", 
                new ChatMessageResponseDto(null, chatRoomId, "system", "채팅방이 존재하지 않습니다", null));
        }
    }
>>>>>>> Stashed changes
}
