package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.service.ChatRoomService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/chat/rooms")
@RequiredArgsConstructor
public class ChatRoomController {

    private final ChatRoomService chatRoomService;

    /**
     * POST /api/chat/rooms
     * 채팅방 생성 (1:1이면 기존 방 재사용)
     *
     * Body: { "name": "홍길동님과의 채팅", "participants": ["userA", "userB"] }
     */
    @PostMapping
    public ResponseEntity<ChatRoomDto.Response> createRoom(
            @RequestBody ChatRoomDto.CreateRequest request
    ) {
        return ResponseEntity.ok(chatRoomService.createRoom(request));
    }

    /**
     * GET /api/chat/rooms/{chatRoomId}
     * 채팅방 단건 조회
     */
    @GetMapping("/{chatRoomId}")
    public ResponseEntity<ChatRoomDto.Response> getRoom(
            @PathVariable Long chatRoomId
    ) {
        return ResponseEntity.ok(chatRoomService.getRoom(chatRoomId));
    }

    /**
     * GET /api/chat/rooms?username=userA
     * 내가 참여 중인 채팅방 목록
     */
    @GetMapping
    public ResponseEntity<List<ChatRoomDto.Response>> getMyRooms(
            @RequestParam String username
    ) {
        return ResponseEntity.ok(chatRoomService.getMyRooms(username));
    }

    /**
     * POST /api/chat/rooms/{chatRoomId}/participants
     * 채팅방 참여자 추가
     *
     * Body: { "username": "userC" }
     */
    @PostMapping("/{chatRoomId}/participants")
    public ResponseEntity<ChatRoomDto.Response> addParticipant(
            @PathVariable Long chatRoomId,
            @RequestBody AddParticipantRequest request
    ) {
        return ResponseEntity.ok(chatRoomService.addParticipant(chatRoomId, request.username()));
    }

    // 내부 요청 record
    public record AddParticipantRequest(String username) {}
}
