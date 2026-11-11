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
@RequestMapping("/api/users/me/inquiries")
@Tag(name = "내 문의")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
    responseCode = "401",
    description = "유효한 본인 Bearer JWT가 필요합니다.",
    content =
        @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
    responseCode = "400",
    description = "VALIDATION_FAILED · UUID·본문·페이지 입력 오류, page는 0 이상, size는 1~100",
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
public class InquiryController {
  private final SupportInquiryService service;

  @PostMapping
  @Operation(
      summary = "문의 접수",
      description =
          "JWT 본인 문의만 접수합니다. requestId(UUID), title(공백 제외 1~100자), content(공백 제외 1~5000자)가 필수입니다."
              + " 원문 길이도 상한을 넘을 수 없고 앞뒤 공백은 제거합니다. DB 커밋 성공 후에만 고유 id를 반환합니다. 같은 회원의 requestId와"
              + " 정규화한 내용이 같으면 기존 id와 현재 상태를 반환합니다. 신규 접수는 회원별 최근 10분 최대 5건이며 동일 내용 재시도는 한도에서"
              + " 제외됩니다.")
  @ApiResponse(responseCode = "200", description = "DB에 저장된 문의와 고유 id. 동일 접수 재시도도 200")
  @ApiResponse(
      responseCode = "409",
      description = "INQUIRY_REQUEST_CONFLICT · 같은 requestId의 내용이 다름",
      content =
          @Content(
              mediaType = "application/json",
              schema = @Schema(implementation = ErrorResponse.class)))
  @ApiResponse(
      responseCode = "429",
      description = "INQUIRY_RATE_LIMITED · 최근 10분 신규 문의 5건 초과",
      content =
          @Content(
              mediaType = "application/json",
              schema = @Schema(implementation = ErrorResponse.class)))
  @ApiResponse(
      responseCode = "500",
      description = "INTERNAL_SERVER_ERROR · 저장 또는 커밋 실패, 성공 응답·접수 ID 미반환",
      content =
          @Content(
              mediaType = "application/json",
              schema = @Schema(implementation = ErrorResponse.class)))
  public ResponseEntity<Inquiry> create(
      @AuthenticationPrincipal JwtPrincipal p, @Valid @RequestBody InquiryRequest r) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.create(p.id(), r));
  }

  @GetMapping
  @Operation(
      summary = "내 문의 목록",
      description =
          "JWT 본인 문의만 조회합니다. page=0, size=20이 기본이며 size는 1~100입니다. createdAt DESC, id DESC로 고정"
              + " 정렬합니다. 빈 결과·범위 밖 페이지도 200과 빈 content를 반환합니다. 정렬 변경은 지원하지 않습니다.")
  @ApiResponse(responseCode = "200", description = "content, page, size, totalElements, totalPages")
  public ResponseEntity<InquiryPage> list(
      @AuthenticationPrincipal JwtPrincipal p,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(service.mine(p.id(), page, size));
  }

  @GetMapping("/{id}")
  @Operation(
      summary = "내 문의 상세·처리 상태",
      description = "본인의 문의만 조회합니다. 타인의 ID도 존재하지 않는 ID와 동일하게 404를 반환합니다.")
  @ApiResponse(responseCode = "200", description = "문의 본문·상태·답변·접수 및 갱신 시각")
  @ApiResponse(
      responseCode = "404",
      description = "INQUIRY_NOT_FOUND",
      content =
          @Content(
              mediaType = "application/json",
              schema = @Schema(implementation = ErrorResponse.class)))
  public ResponseEntity<Inquiry> detail(
      @AuthenticationPrincipal JwtPrincipal p, @PathVariable Long id) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.own(p.id(), id));
  }
}
