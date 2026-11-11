package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.user.dto.PublicUserProfileDto.Response;
import com.haazy.org.backend.user.service.UserProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/{userId}/profile")
@RequiredArgsConstructor
@Tag(name = "회원 프로필", description = "로그인 회원에게 공개하는 다른 회원의 프로필")
@SecurityRequirement(name = "bearerAuth")
public class PublicUserProfileController {
    private final UserProfileService profiles;

    @GetMapping
    @Operation(summary = "회원 공개 프로필 조회", description = "로그인한 회원이 사용자 ID로 공개 프로필을 조회합니다. 닉네임·등급·기본 이미지 ID·자기소개·포인트 잔액·완료 수행 건수·현재 커뮤니티 글 수와 해당 회원이 작성한 모집 중 심부름을 반환합니다. 실명·이메일·연락처·인증정보는 포함하지 않습니다. 심부름은 MATCHING 상태만 작성 시각·ID 내림차순으로 조회하며 각 글의 photos에 활성 사진 메타데이터를 제공합니다. 사진이 없으면 []이며 url 조회에도 Bearer 헤더가 필요합니다. page는 0부터, size는 기본 20·최대 100입니다. 전체 활동 집계는 페이지에 영향받지 않습니다. 빈 목록은 content: []이며 소개가 없으면 빈 문자열입니다.")
    @ApiResponse(responseCode = "200", description = "공개 프로필과 모집 중 심부름 페이지",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class)))
    @ApiResponse(responseCode = "400", description = "잘못된 사용자 ID 또는 페이지 조건(VALIDATION_FAILED)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "유효한 Bearer JWT 필요(UNAUTHORIZED)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "회원 없음(USER_NOT_FOUND)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Response> getProfile(
            @Parameter(description = "조회할 회원 ID", example = "7") @PathVariable @Positive Long userId,
            @Parameter(description = "모집 중 심부름의 페이지. 0부터 시작") @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "페이지당 심부름 수. 1~100") @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(profiles.getPublicProfile(userId, page, size));
    }
}
