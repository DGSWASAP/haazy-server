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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;

@RestController
@RequestMapping("/api/chat/rooms")
@RequiredArgsConstructor
@Tag(name="채팅",description="참여자와 발신자의 본인 판별은 숫자 회원 ID 사용. 이메일 필드는 구버전 호환용")
@SecurityRequirement(name="bearerAuth")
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
    @Operation(summary="이메일 목록으로 채팅방 생성(호환)",description="participants는 이메일 목록이며 호출자를 자동 추가합니다. 등록된 회원만 2~20명, 이름 1~100자. 정규화 후 2명이면 기존 일반 1:1 방을 재사용합니다. 새 앱의 문의방은 문의 API 사용. 메시지 ID와 읽음 위치·unreadCount·닉네임 members를 함께 반환합니다.")
    public ResponseEntity<ChatRoomDto.Response> createRoom(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ChatRoomDto.CreateRequest request
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(chatRoomService.createRoom(request, principal.id()));
    }

    @GetMapping("/candidates")
    @Operation(summary="채팅 상대 이름 검색")
    public ResponseEntity<List<ChatRoomDto.Candidate>> candidates(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam @NotBlank @Size(max=100) String name) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(chatRoomService.searchPeople(principal.id(), name));
    }

    @PostMapping("/by-members")
    @Operation(summary="선택한 회원 ID로 채팅방 생성")
    public ResponseEntity<ChatRoomDto.Response> createRoomByIds(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ChatRoomDto.CreateByIdsRequest request) {
        return ResponseEntity.ok(chatRoomService.createRoomByIds(request, principal.id()));
    }

    /**
     * GET /api/chat/rooms/{chatRoomId}
     * 채팅방 단건 조회 — 본인이 참여 중인 방만 조회 가능
     */
    @GetMapping("/{chatRoomId}")
    @Operation(summary="참여 중인 대화 상세",description="회원 ID 멤버십으로 검사합니다. members는 공개 표시 정보·읽음 위치, unreadCount는 본인 기준의 전체 안 읽은 상대 메시지 수입니다. 초대 전 이력은 미리보기에서도 제외합니다.")
    public ResponseEntity<ChatRoomDto.Response> getRoom(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable @Positive Long chatRoomId
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(chatRoomService.getRoom(chatRoomId, principal.id()));
    }

    @DeleteMapping("/{chatRoomId}/participants/me")
    @Operation(summary = "내 채팅방 나가기", description = "현재 회원의 참여만 종료합니다. 다른 참여자와 기존 메시지는 유지됩니다.")
    public ResponseEntity<Void> leave(@AuthenticationPrincipal JwtPrincipal principal,
                                      @PathVariable @Positive Long chatRoomId) {
        chatRoomService.leave(chatRoomId, principal.id());
        return ResponseEntity.noContent().build();
    }

    /**
     * GET /api/chat/rooms/my
     * 내가 참여 중인 채팅방 목록. JWT의 회원 ID로 조회한다.
     */
    @GetMapping("/my")
    @Operation(summary="내 대화방 전체 배열(호환)",description="최신 메시지 ID·방 ID 내림차순. 새 앱은 /my/page의 페이지 응답을 사용합니다. 다른 회원 ID로 조회할 수 없습니다.")
    public ResponseEntity<List<ChatRoomDto.Response>> getMyRooms(
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(chatRoomService.getMyRooms(principal.id()));
    }

    /**
     * POST /api/chat/rooms/{chatRoomId}/participants
     * 그룹 채팅방 참여자 추가 — 방을 만든 사용자만 추가 가능
     *
     * Body: { "username": "userC@email.com" }
     */
    @PostMapping("/{chatRoomId}/participants")
    @Operation(summary="그룹방에 회원 초대",description="그룹방 작성자만 등록된 이메일을 초대합니다. username은 이메일이고 최대 254자입니다. 일반 1:1방은 403 CHAT_DIRECT_INVITE_NOT_ALLOWED이며, 여러 명이 대화하려면 기존 상대와 초대할 사람을 모두 넣어(본인 포함 3명 이상) 새 그룹방을 만듭니다(2명이면 1:1 방이 됩니다). 문의방에는 추가할 수 없고 최대 20명입니다. 새 참여자는 초대 이후 메시지·사진만 볼 수 있고 반복 초대는 최초 이력 기준을 유지합니다.")
    public ResponseEntity<ChatRoomDto.Response> addParticipant(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable @Positive Long chatRoomId,
            @Valid @RequestBody AddParticipantRequest request
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(chatRoomService.addParticipant(chatRoomId, request.username(), principal.id()));
    }

    // 내부 요청 record
    public record AddParticipantRequest(@NotBlank @Email @Size(max=254) String username) {}
}

