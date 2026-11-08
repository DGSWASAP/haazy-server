package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.service.ChatRoomService;
import com.haazy.org.backend.security.JwtPrincipal;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
     * 요청자의 email이 participants에 포함되지 않아도 서버가 자동으로 추가한다.
     *
     * Body: { "name": "홍길동님과의 채팅", "participants": ["userA@email.com", "userB@email.com"] }
     */
    @PostMapping
    public ResponseEntity<ChatRoomDto.Response> createRoom(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ChatRoomDto.CreateRequest request
    ) {
        return ResponseEntity.ok(chatRoomService.createRoom(request, principal.email()));
    }

    /**
     * GET /api/chat/rooms/{chatRoomId}
     * 채팅방 단건 조회 — 본인이 참여 중인 방만 조회 가능
     */
    @GetMapping("/{chatRoomId}")
    public ResponseEntity<ChatRoomDto.Response> getRoom(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long chatRoomId
    ) {
        return ResponseEntity.ok(chatRoomService.getRoom(chatRoomId, principal.email()));
    }

    /**
     * GET /api/chat/rooms/my
     * 내가 참여 중인 채팅방 목록 — JWT에서 email을 추출하므로 위조 불가
     */
    @GetMapping("/my")
    public ResponseEntity<List<ChatRoomDto.Response>> getMyRooms(
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        return ResponseEntity.ok(chatRoomService.getMyRooms(principal.email()));
    }

    /**
     * POST /api/chat/rooms/{chatRoomId}/participants
     * 그룹 채팅방 참여자 추가 — 방을 만든 사용자만 추가 가능
     *
     * Body: { "username": "userC@email.com" }
     */
    @PostMapping("/{chatRoomId}/participants")
    public ResponseEntity<ChatRoomDto.Response> addParticipant(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long chatRoomId,
            @RequestBody AddParticipantRequest request
    ) {
        return ResponseEntity.ok(chatRoomService.addParticipant(chatRoomId, request.username(), principal.email()));
    }

    // 내부 요청 record
    public record AddParticipantRequest(String username) {}
}

