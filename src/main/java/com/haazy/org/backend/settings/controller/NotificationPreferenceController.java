package com.haazy.org.backend.settings.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.settings.dto.SettingsDto.*;
import com.haazy.org.backend.settings.service.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/users/me/notification-settings")
@Tag(name = "알림 수신 설정")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
    responseCode = "401",
    description = "UNAUTHORIZED",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
    responseCode = "404",
    description = "USER_NOT_FOUND",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
    responseCode = "500",
    description = "INTERNAL_SERVER_ERROR",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
public class NotificationPreferenceController {
  private final NotificationPreferenceService service;

  @GetMapping
  @Operation(
      summary = "내 알림 수신 설정",
      description =
          "JWT 본인의 DB 설정을 조회합니다. 첫 조회는 pushEnabled·chatEnabled·errandEnabled·noticeEnabled 모두 true인 행을 저장합니다. OS"
              + " 알림 권한이나 기기 토큰 상태를 의미하지 않습니다.")
  @ApiResponse(responseCode = "200", description = "pushEnabled, chatEnabled, errandEnabled, noticeEnabled")
  public ResponseEntity<Preferences> get(@AuthenticationPrincipal JwtPrincipal p) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(p.id()));
  }

  @PatchMapping
  @Operation(
      summary = "내 알림 수신 설정 부분 수정",
      description =
          "pushEnabled·chatEnabled·errandEnabled·noticeEnabled 중 boolean을 최소 1개 전송합니다. 생략·null은 기존 값 유지, false는"
              + " 끄기입니다. 전체 푸시를 꺼도 개별 선택값은 보존합니다. 대상 회원은 JWT로 결정합니다.")
  @ApiResponse(responseCode = "200", description = "저장 완료한 본인 설정")
  @ApiResponse(
      responseCode = "400",
      description = "VALIDATION_FAILED · 수정값 없음 또는 잘못된 boolean/JSON",
      content =
          @Content(
              mediaType = "application/json",
              schema = @Schema(implementation = ErrorResponse.class)))
  public ResponseEntity<Preferences> update(
      @AuthenticationPrincipal JwtPrincipal p, @Valid @RequestBody PreferencePatch r) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.update(p.id(), r));
  }
}
