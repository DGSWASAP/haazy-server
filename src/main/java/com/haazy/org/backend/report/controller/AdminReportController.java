package com.haazy.org.backend.report.controller;

import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.report.dto.ReportDto.*;
import com.haazy.org.backend.report.entity.Report.Status;
import com.haazy.org.backend.report.service.ReportService;
import com.haazy.org.backend.security.JwtPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/admin/reports", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "관리자 신고 처리")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
        responseCode = "401",
        description = "Bearer 인증 필요",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
        responseCode = "403",
        description = "관리자 권한 필요",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
public class AdminReportController {
    private final ReportService reports;

    @GetMapping
    @Operation(
            summary = "관리자 신고 목록",
            description = "status 필터를 선택할 수 있습니다. page는 0부터, size는 1~100입니다.")
    public ResponseEntity<PageResponse<AdminSummary>> list(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) Status status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reports.all(principal.id(), status, page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "관리자 신고 상세", description = "신고 기록과 대상의 현재 텍스트 미리보기를 조회합니다.")
    @ApiResponse(
            responseCode = "404",
            description = "REPORT_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<AdminDetail> detail(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable @Positive Long id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reports.detail(principal.id(), id));
    }

    @GetMapping("/{id}/messages")
    @Operation(summary = "신고된 채팅방의 전체 대화 조회", description = "신고에 기록된 방의 메시지를 오래된 순으로 반환합니다. size는 1~100입니다.")
    public ResponseEntity<PageResponse<ReportMessage>> messages(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable @Positive Long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reports.chatMessages(principal.id(), id, page, size));
    }

    @GetMapping(value = "/{id}/messages/{messageId}/photo", produces = MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary = "신고된 채팅방의 사진 조회")
    public ResponseEntity<byte[]> photo(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable @Positive Long id,
            @PathVariable @Positive Long messageId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .body(reports.chatPhoto(principal.id(), id, messageId));
    }

    @PatchMapping("/{id}")
    @Operation(
            summary = "관리자 신고 처리",
            description = "RESOLVED 또는 DISMISSED가 필수이며 처리 메모는 선택입니다. PENDING 상태에 메모만 저장할 수 없습니다. 같은 결과와 메모의 재전송은 최초 처리 이력을 반환합니다.")
    @ApiResponse(
            responseCode = "400",
            description = "VALIDATION_FAILED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "404",
            description = "REPORT_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "409",
            description = "REPORT_ALREADY_PROCESSED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<AdminSummary> process(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable @Positive Long id,
            @Valid @RequestBody ProcessRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reports.process(principal.id(), id, request));
    }
}
