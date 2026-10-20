package com.haazy.org.backend.ai.controller;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.AiPostDraftService;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "AI 게시글 초안", description = "로그인한 사용자의 사진으로 서버에서 선택한 AI가 제목·본문 초안을 만듭니다.")
public class AiPostController {
    private final AiPostDraftService service;

    @PostMapping(value = "/post-drafts", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "사진으로 게시글 초안 생성", description = """
            Bearer JWT가 필요합니다. multipart/form-data로 image(JPEG/PNG, 5MiB 이하),
            postType(COMMUNITY/LOST/FOUND/ERRAND, 기본 COMMUNITY), context(선택, 최대 1000자)를 보냅니다.
            원본 사진은 서버에 저장하지 않으며 크기 축소 및 메타데이터 제거 후 외부 AI로 전송합니다.
            제목·본문만 반환하고 게시글을 저장하지 않습니다. 사진으로 알 수 없는 장소·날짜·보상금은 별도 입력해야 합니다.
            기본 요청 제한은 사용자당 10초에 한 번, 서버 전체 동시 2건입니다.
            """)
    @ApiResponse(responseCode = "200", description = "사용자가 확인·수정할 title/content 초안")
    @ApiResponse(responseCode = "400", description = "이미지 누락·훼손·지원하지 않는 형식·입력값 오류")
    @ApiResponse(responseCode = "401", description = "유효한 로그인 토큰 필요")
    @ApiResponse(responseCode = "413", description = "업로드 크기 초과")
    @ApiResponse(responseCode = "422", description = "AI 서비스가 사진 처리를 거부함")
    @ApiResponse(responseCode = "429", description = "사용자·동시 요청 또는 AI 제공자 호출 제한")
    @ApiResponse(responseCode = "502", description = "AI 제공자 오류, 생성이 중단된 응답 또는 유효하지 않은 초안")
    @ApiResponse(responseCode = "503", description = "API 키 미설정 또는 AI 서비스 연결 불가")
    @ApiResponse(responseCode = "504", description = "AI 응답 시간 초과")
    public ResponseEntity<DraftResponse> generate(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Parameter(description = "실제 JPEG/PNG 이미지, 최대 5MiB") @RequestParam("image") MultipartFile image,
            @RequestParam(defaultValue = "COMMUNITY") PostType postType,
            @RequestParam(defaultValue = "") String context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.generate(principal.id(), image, postType, context));
    }
}
