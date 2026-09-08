package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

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
        ChatMessageResponseDto response = chatService.sendMessage(chatRoomId, request);
        messagingTemplate.convertAndSend("/topic/chat." + chatRoomId, response);
    }
}
