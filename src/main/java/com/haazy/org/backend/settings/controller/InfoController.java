package com.haazy.org.backend.settings.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.settings.dto.SettingsDto.*;
import com.haazy.org.backend.settings.service.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@Tag(name = "설정·안내")
@ApiResponse(
    responseCode = "500",
    description = "INTERNAL_SERVER_ERROR",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
public class InfoController {
  private final GuideService guides;

  @GetMapping("/api/info/public")
  @Operation(
      summary = "가입 전 공개 안내 링크",
      description =
          "인증 없이 약관·개인정보 처리방침 URL을 조회합니다. HTTPS URL이 없으면 UNCONFIGURED와 null, 잘못된 설정이면"
              + " INVALID_CONFIGURATION과 null입니다. 약관 URL과 버전이 모두 설정되면 termsVersion을 반환합니다.")
  @ApiResponse(responseCode = "200", description = "terms·privacy의 설정 상태와 URL, 현재 약관 버전")
  public PublicGuides publicGuides() {
    return guides.publicGuides();
  }

  @GetMapping("/api/info/member")
  @SecurityRequirement(name = "bearerAuth")
  @Operation(
      summary = "회원 공지 링크",
      description =
          "로그인한 회원에게만 공지 URL을 제공합니다. 미설정이면 UNCONFIGURED, 잘못된 설정이면 INVALID_CONFIGURATION이며 URL은"
              + " null입니다.")
  @ApiResponse(responseCode = "200", description = "notices의 설정 상태와 URL")
  @ApiResponse(
      responseCode = "401",
      description = "UNAUTHORIZED",
      content =
          @Content(
              mediaType = "application/json",
              schema = @Schema(implementation = ErrorResponse.class)))
  public ResponseEntity<MemberGuides> memberGuides() {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guides.memberGuides());
  }
}
