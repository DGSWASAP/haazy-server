package com.haazy.org.backend.notice.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.notice.dto.NoticeDto.*;
import com.haazy.org.backend.notice.service.NoticeService;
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
@RequestMapping(value = "/api/admin/notices", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "관리자 공지 관리")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
        responseCode = "401",
        description = "Bearer 인증 필요",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(
        responseCode = "403",
        description = "관리자 권한 필요",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
public class AdminNoticeController {
    private final NoticeService notices;

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "공지 작성", description = "제목은 100자, 본문은 5000자까지입니다. 앞뒤 공백은 제거해 저장합니다.")
    @ApiResponse(responseCode = "201", description = "작성한 공지. Location 헤더에 회원용 상세 경로")
    @ApiResponse(
            responseCode = "400",
            description = "VALIDATION_FAILED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Detail> create(
            @AuthenticationPrincipal JwtPrincipal principal, @Valid @RequestBody WriteRequest request) {
        Detail notice = notices.create(principal.id(), request);
        return ResponseEntity.created(URI.create("/api/notices/" + notice.id()))
                .cacheControl(CacheControl.noStore())
                .body(notice);
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "공지 수정", description = "제목과 본문을 모두 보냅니다. updatedAt이 갱신되고 작성 시각은 유지됩니다.")
    @ApiResponse(
            responseCode = "400",
            description = "VALIDATION_FAILED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "404",
            description = "NOTICE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Detail> update(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable @Positive Long id,
            @Valid @RequestBody WriteRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(notices.update(principal.id(), id, request));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "공지 삭제", description = "공지를 완전히 삭제합니다.")
    @ApiResponse(responseCode = "204", description = "삭제됨")
    @ApiResponse(
            responseCode = "404",
            description = "NOTICE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable @Positive Long id) {
        notices.delete(principal.id(), id);
        return ResponseEntity.noContent().build();
    }
}
