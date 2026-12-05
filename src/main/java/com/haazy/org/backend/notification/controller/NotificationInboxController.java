package com.haazy.org.backend.notification.controller;

import com.haazy.org.backend.notification.service.NotificationInbox;
import com.haazy.org.backend.notification.service.NotificationInbox.Page;
import com.haazy.org.backend.notification.service.NotificationInbox.Source;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users/me/notifications")
@SecurityRequirement(name = "bearerAuth")
@RequiredArgsConstructor
public class NotificationInboxController {
    private final NotificationInbox inbox;

    @GetMapping
    @Operation(summary = "내 알림함", description = "푸시 항목, 공지 및 채팅 초대를 최신순으로 반환합니다. newUntil은 마지막 최근 미확인 알림의 24시간 만료 시각입니다.")
    public ResponseEntity<Page> page(@AuthenticationPrincipal JwtPrincipal member,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(inbox.page(member.id(), page, size));
    }

    @PutMapping("/{source}/{id}/read")
    @Operation(summary = "내 알림 읽음 처리", description = "같은 항목을 반복 확인해도 최초 읽음 시각을 유지합니다.")
    public ResponseEntity<Void> read(@AuthenticationPrincipal JwtPrincipal member,
            @PathVariable Source source, @PathVariable @Positive Long id) {
        inbox.read(member.id(), source, id);
        return ResponseEntity.noContent().build();
    }
}
