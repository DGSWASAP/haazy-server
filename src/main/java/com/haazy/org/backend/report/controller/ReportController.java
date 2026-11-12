package com.haazy.org.backend.report.controller;

import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.report.dto.ReportDto.CreateRequest;
import com.haazy.org.backend.report.dto.ReportDto.Response;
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

import java.net.URI;

@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/users/me/reports", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "신고")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
        responseCode = "401",
        description = "Bearer 인증 필요",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
public class ReportController {
    private final ReportService reports;

    @PostMapping
    @Operation(
            summary = "신고 접수",
            description =
                    "대상 종류와 ID, 신고 사유, 요청 UUID를 전송합니다. 같은 UUID와 내용은 기존 접수 ID를 반환합니다. 채팅 메시지는 본인이 볼"
                            + " 수 있는 메시지만 신고할 수 있습니다.")
    @ApiResponse(responseCode = "201", description = "접수 ID와 신고 상태", useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "400",
            description = "VALIDATION_FAILED 또는 REPORT_SELF_TARGET",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "404",
            description = "REPORT_TARGET_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "409",
            description = "REPORT_REQUEST_CONFLICT",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Response> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody CreateRequest request) {
        var report = reports.create(principal.id(), request);
        return ResponseEntity.created(URI.create("/api/users/me/reports/" + report.id()))
                .cacheControl(CacheControl.noStore())
                .body(report);
    }

    @GetMapping
    @Operation(
            summary = "내 신고 목록",
            description = "최신 접수부터 조회합니다. page는 0부터, size는 1~100입니다. 빈 목록은 content가 빈 배열입니다.")
    public ResponseEntity<PageResponse<Response>> mine(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reports.mine(principal.id(), page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "내 신고 상세")
    @ApiResponse(
            responseCode = "404",
            description = "REPORT_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Response> detail(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable @Positive Long id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reports.own(principal.id(), id));
    }
}
