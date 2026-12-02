package com.haazy.org.backend.notice.controller;

import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.notice.dto.NoticeDto.*;
import com.haazy.org.backend.notice.service.NoticeService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.constraints.Positive;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/notices", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "공지사항")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
        responseCode = "401",
        description = "Bearer 인증 필요",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
public class NoticeController {
    private final NoticeService notices;

    @GetMapping
    @Operation(
            summary = "공지 목록",
            description = "로그인한 회원이 조회합니다. 최신순(createdAt DESC, id DESC)이며 page는 0부터, size는 1~100입니다. 본문은 상세에서 받습니다.")
    @ApiResponse(
            responseCode = "400",
            description = "VALIDATION_FAILED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<PageResponse<Summary>> list(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notices.list(page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "공지 상세")
    @ApiResponse(
            responseCode = "404",
            description = "NOTICE_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Detail> detail(@PathVariable @Positive Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notices.detail(id));
    }
}
