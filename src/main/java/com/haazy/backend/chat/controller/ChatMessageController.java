package com.haazy.backend.chat.controller;

import com.haazy.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.backend.chat.dto.ChatMessageResponseDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.projection.Accessor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Controller;

import static org.hibernate.query.sqm.tree.SqmNode.log;

@Controller
@RequiredArgsConstructor
public class ChatMessageController {

    private final SimpMessagingTemplate messagingTemplate;

    @MessageMapping("/chat.{chatRoomId}")
    public void sendMessage(
            ChatMessageRequestDto request,
            @DestinationVariable Long chatRoomId
    ) {
        if ("트레".equals(request.getUsername())) {
            throw new RuntimeException("트레는 채팅을 할 수 없습니다.");
        }

        ChatMessageResponseDto response = new ChatMessageResponseDto(request.getUsername(), request.getContent());

        messagingTemplate.convertAndSend("/subscribe/chat." + chatRoomId, response);
    }
}