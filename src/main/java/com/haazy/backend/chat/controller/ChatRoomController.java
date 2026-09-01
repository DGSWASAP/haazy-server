package com.haazy.backend.chat.controller;

import com.haazy.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.backend.chat.dto.ChatMessageResponseDto;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatRoomController {

    @PostMapping("/chat")
    public ResponseEntity<ChatMessageResponseDto> sendMessage(@RequestBody ChatMessageRequestDto request) {
        ChatMessageResponseDto response = new ChatMessageResponseDto(request.getUsername(), request.getContent());
        return ResponseEntity.ok(response);
    }
}