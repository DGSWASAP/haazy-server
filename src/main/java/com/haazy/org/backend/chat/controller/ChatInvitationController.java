package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.ChatRoomDto.Candidate;
import com.haazy.org.backend.chat.service.ChatInvitationService;
import com.haazy.org.backend.chat.service.ChatInvitationService.Preview;
import com.haazy.org.backend.chat.service.ChatInvitationService.Receipt;
import com.haazy.org.backend.notification.entity.Notification.InvitationStatus;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat")
@SecurityRequirement(name = "bearerAuth")
@RequiredArgsConstructor
public class ChatInvitationController {
    private final ChatInvitationService invitations;

    public record InviteRequest(@NotNull @Positive Long recipientId) {}
    public record DecisionRequest(@NotNull InvitationStatus status) {}

    @PostMapping("/rooms/{roomId}/invitations")
    @Operation(summary = "그룹방 초대 요청", description = "현재 그룹방 참여자라면 누구나 보낼 수 있으며, 받는 사람이 수락하기 전에는 참여자가 변경되지 않습니다.")
    public Receipt invite(@AuthenticationPrincipal JwtPrincipal member, @PathVariable @Positive Long roomId,
                          @Valid @RequestBody InviteRequest body) {
        return invitations.invite(roomId, member.id(), body.recipientId());
    }

    @GetMapping("/rooms/{roomId}/invitations")
    @Operation(summary = "참여 중인 방의 수락 대기 초대 대상")
    public ResponseEntity<List<Candidate>> pending(@AuthenticationPrincipal JwtPrincipal member,
                                                   @PathVariable @Positive Long roomId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invitations.pending(roomId, member.id()));
    }

    @GetMapping("/invitations/{id}")
    @Operation(summary = "받은 초대의 현재 참여자 미리보기")
    public ResponseEntity<Preview> preview(@AuthenticationPrincipal JwtPrincipal member, @PathVariable @Positive Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invitations.preview(id, member.id()));
    }

    @PutMapping("/invitations/{id}/decision")
    @Operation(summary = "받은 초대 수락 또는 거절", description = "ACCEPTED 또는 DECLINED를 보냅니다. 같은 결과를 재전송할 수 있습니다.")
    public Receipt decide(@AuthenticationPrincipal JwtPrincipal member, @PathVariable @Positive Long id,
                          @Valid @RequestBody DecisionRequest body) {
        return invitations.decide(id, member.id(), body.status());
    }
}
