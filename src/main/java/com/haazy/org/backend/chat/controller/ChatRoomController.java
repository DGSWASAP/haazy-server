package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;
import com.haazy.org.backend.chat.entity.ChatRoom;
import java.util.Map;


import java.net.URI;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat")
public class ChatRoomController {

    private final ChatService chatService;
    private final SimpMessagingTemplate messagingTemplate;

    @PostMapping("/rooms")
    public ResponseEntity<ChatRoom> createChatRoom(@RequestBody Map<String, String> request) {
        String name = (request != null && request.containsKey("name")) ? request.get("name") : "Test Room";
        ChatRoom room = chatService.createChatRoom(name);
        return ResponseEntity.ok(room);
    }

    @PostMapping("/messages/{chatRoomId}")
    public ResponseEntity<ChatMessageResponseDto> sendMessage(
            @PathVariable Long chatRoomId,
            @RequestBody ChatMessageRequestDto request
    ) {
        ChatMessageResponseDto response = chatService.sendMessage(chatRoomId, request);
        messagingTemplate.convertAndSend("/topic/chat." + chatRoomId, response);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/messages/{chatRoomId}")
    public ResponseEntity<?> getMessages(@PathVariable Long chatRoomId) {
        return ResponseEntity.ok(chatService.getMessages(chatRoomId));
    }
}
