package com.haazy.org.backend.notification.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.notification.dto.NotificationDto.*;
import com.haazy.org.backend.notification.service.NotificationService;
import com.haazy.org.backend.security.JwtPrincipal;

import io.swagger.v3.oas.annotations.*;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping(value = "/api/push", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@Tag(
        name = "모바일 푸시",
        description =
                "Android/iOS FCM 기기 등록과 기기별 수신 설정. 계정 설정은 /api/users/me/notification-settings를"
                    + " 사용합니다.")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
        responseCode = "401",
        description = "유효한 JWT 필요. 기기 등록은 sid가 있는 최신 로그인 세션 필요(PUSH_LOGIN_REQUIRED)",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
        responseCode = "400",
        description = "필수값·UUID·토큰·설정 값 오류(VALIDATION_FAILED)",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
public class NotificationController {
    private final NotificationService service;

    @PutMapping("/devices/{installationId}")
    @Operation(
            summary = "FCM 기기 등록·토큰 갱신",
            description =
                    "앱 설치마다 생성해 보관한 UUID를 경로에 사용합니다. Firebase SDK의 토큰과 ANDROID/IOS를 전송합니다. 같은 값"
                        + " 재시도는 중복 기기를 만들지 않고 기존 수신 설정을 유지합니다. JWT의 로그인 세션에 연결되며 로그아웃 시 제거됩니다. 토큰은"
                        + " 응답에 포함하지 않습니다.")
    @ApiResponse(responseCode = "200", description = "기기 등록 또는 갱신 성공", useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "409",
            description = "활성 계정의 다른 기기와 충돌하거나 계정당 10대 제한(PUSH_DEVICE_CONFLICT/PUSH_DEVICE_LIMIT)",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Device> register(
            @AuthenticationPrincipal JwtPrincipal actor,
            @PathVariable UUID installationId,
            @Valid @org.springframework.web.bind.annotation.RequestBody Register request) {
        return ok(service.register(actor, installationId, request));
    }

    @GetMapping("/devices")
    @Operation(
            summary = "본인 푸시 기기 목록",
            description = "최대 10대. installationId·플랫폼·등록 상태·수신 설정만 반환하며 토큰·세션 ID는 제외합니다.")
    public ResponseEntity<List<Device>> devices(@AuthenticationPrincipal JwtPrincipal actor) {
        return ok(service.devices(actor.id()));
    }

    @PatchMapping("/devices/{installationId}")
    @Operation(
            summary = "본인 기기 수신 설정",
            description =
                    "enabled·chatEnabled·errandEnabled 중 변경할 값만 보냅니다. 설정을 변경한 종류의 대기 알림은 재활성화해도 소급"
                        + " 발송하지 않습니다.")
    @ApiResponse(
            responseCode = "404",
            description = "본인 기기가 아님 또는 기기 없음(PUSH_DEVICE_NOT_FOUND)",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Device> deviceSettings(
            @AuthenticationPrincipal JwtPrincipal actor,
            @PathVariable UUID installationId,
            @org.springframework.web.bind.annotation.RequestBody Update request) {
        return ok(service.updateDevice(actor.id(), installationId, request));
    }

    @DeleteMapping("/devices/{installationId}")
    @Operation(
            summary = "본인 기기 등록 해제",
            description =
                    "같은 삭제 재시도도 204. 없는 ID는 성공하며 다른 회원 소유 ID는 404입니다. 가능하면 로그아웃 전에 해제하고, 세션 로그아웃"
                        + " 시에도 자동 제거됩니다.")
    @ApiResponse(responseCode = "204", description = "등록 해제 완료", content = @Content)
    public ResponseEntity<Void> unregister(
            @AuthenticationPrincipal JwtPrincipal actor, @PathVariable UUID installationId) {
        service.unregister(actor.id(), installationId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
