package com.haazy.org.backend.block.controller;

import com.haazy.org.backend.block.dto.BlockDto.Response;
import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.security.JwtPrincipal;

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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/users/me/blocks", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "회원 차단")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(
        responseCode = "401",
        description = "Bearer 인증 필요",
        content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
public class BlockController {
    private final BlockService blocks;

    @GetMapping
    @Operation(summary = "내가 차단한 회원 목록", description = "최신 차단부터 조회합니다. page는 0부터, size는 1~100입니다.")
    public ResponseEntity<PageResponse<Response>> mine(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(blocks.mine(principal.id(), page, size));
    }

    @PutMapping("/{userId}")
    @Operation(
            summary = "회원 차단",
            description = "한쪽이 차단하면 양쪽의 개인 메시지와 새 심부름 매칭이 제한됩니다. 같은 차단 요청은 최초 기록을 반환합니다.")
    @ApiResponse(
            responseCode = "400",
            description = "VALIDATION_FAILED",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(
            responseCode = "404",
            description = "USER_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Response> block(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable @Positive Long userId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(blocks.block(principal.id(), userId));
    }

    @DeleteMapping("/{userId}")
    @Operation(summary = "내 차단 해제", description = "호출자가 설정한 차단을 해제합니다. 이미 해제한 차단은 204입니다.")
    @ApiResponse(responseCode = "204", description = "차단 해제", content = @Content)
    @ApiResponse(
            responseCode = "404",
            description = "USER_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Void> unblock(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable @Positive Long userId) {
        blocks.unblock(principal.id(), userId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
