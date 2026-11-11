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
@RequestMapping("/api/admin/inquiries")
@Tag(name = "문의 관리")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
    responseCode = "401",
    description = "UNAUTHORIZED",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
    responseCode = "403",
    description = "FORBIDDEN · 현재 DB 등급이 ADMIN인 회원만 접근",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
    responseCode = "400",
    description = "VALIDATION_FAILED · 본문·ID·페이지 입력 오류",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
    responseCode = "404",
    description = "INQUIRY_NOT_FOUND",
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
public class AdminInquiryController {
  private final SupportInquiryService service;

  @GetMapping
  @Operation(
      summary = "관리자 전체 문의 목록",
      description =
          "page=0, size=20, size 1~100, page 0 이상. createdAt DESC, id DESC 고정. 빈 결과·범위 밖 페이지는 200과"
              + " 빈 content를 반환합니다.")
  @ApiResponse(responseCode = "200", description = "content, page, size, totalElements, totalPages")
  public ResponseEntity<InquiryPage> all(
      @AuthenticationPrincipal JwtPrincipal p,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(service.all(p.id(), page, size));
  }

  @GetMapping("/{id}")
  @Operation(summary = "관리자 문의 상세", description = "관리자만 다른 회원의 문의 본문과 처리 상태를 조회할 수 있습니다.")
  @ApiResponse(responseCode = "200", description = "문의 상세·처리 상태")
  public ResponseEntity<Inquiry> detail(
      @AuthenticationPrincipal JwtPrincipal p, @PathVariable Long id) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(service.detail(p.id(), id));
  }

  @PatchMapping("/{id}")
  @Operation(
      summary = "문의 답변·상태 처리",
      description =
          "status는 OPEN, ANSWERED, CLOSED 중 하나입니다. answer는 최대 5000자이며 ANSWERED에는 공백이 아닌 답변이 필수입니다."
              + " 앞뒤 공백을 제거합니다. 이 요청은 상태와 답변을 함께 교체하며 답변 생략·null은 기존 답변을 지웁니다. 현재 관리자 ID와 처리 시각을"
              + " 저장합니다.")
  @ApiResponse(responseCode = "200", description = "저장된 상태와 답변")
  public ResponseEntity<Inquiry> process(
      @AuthenticationPrincipal JwtPrincipal p,
      @PathVariable Long id,
      @Valid @RequestBody ProcessRequest r) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(service.process(p.id(), id, r));
  }
}
