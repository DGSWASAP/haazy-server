package com.haazy.backend.chat.controller;

import com.haazy.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.backend.chat.dto.ChatMessageResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
public class ChatMessageController {

    private final SimpMessagingTemplate messagingTemplate;

    @MessageMapping("/chat.{chatRoomId}")
    public void sendMessage(
            ChatMessageRequestDto request,
            @DestinationVariable("chatRoomId") Long chatRoomId) {

        ChatMessageResponseDto response = new ChatMessageResponseDto(request.getUsername(), request.getContent());

        messagingTemplate.convertAndSend("/subscribe/chat." + chatRoomId, response);
    }
}