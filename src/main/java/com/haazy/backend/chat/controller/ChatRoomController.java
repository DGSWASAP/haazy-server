package com.haazy.backend.chat.controller;


import com.haazy.backend.chat.dto.ChatMessageDto;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;

public class ChatRoomController {

    @PostMapping("/chat")
    public ResponseEntity<Void> sendMessage(ChatMessageDto.ChatMessageRequest request) {
        return ResponseEntity.ok().build();
    }
}
