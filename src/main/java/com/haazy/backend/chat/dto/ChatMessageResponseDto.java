package com.haazy.backend.chat.dto;

import lombok.Getter;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.SendTo;

@Getter
@AllArgsConstructor
@NoArgsConstructor
public class ChatMessageResponseDto {
    private String username;
    private String content;
}