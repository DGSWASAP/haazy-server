package com.haazy.org.backend.community.controller;

import com.haazy.org.backend.community.service.CommunityLikeService;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/community/posts/{postId}/likes")
@RequiredArgsConstructor
@Tag(name = "커뮤니티 좋아요", description = "게시글 좋아요 API. 모든 요청에 Bearer JWT가 필요합니다.")
public class CommunityLikeController {

    private final CommunityLikeService communityLikeService;

    @PostMapping
    @Operation(summary = "좋아요 추가", description = "로그인한 사용자가 게시글에 좋아요를 추가합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "추가 완료"),
            @ApiResponse(responseCode = "404", description = "게시글 없음"),
            @ApiResponse(responseCode = "409", description = "이미 좋아요한 게시글")
    })
    public ResponseEntity<Void> like(
            @PathVariable Long postId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityLikeService.like(postId, principal.id());
        return ResponseEntity.status(201).build();
    }

    @DeleteMapping
    @Operation(summary = "좋아요 취소", description = "로그인한 사용자의 좋아요를 취소합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "취소 완료"),
            @ApiResponse(responseCode = "404", description = "게시글 또는 좋아요 기록 없음")
    })
    public ResponseEntity<Void> unlike(
            @PathVariable Long postId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityLikeService.unlike(postId, principal.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @Operation(summary = "내 좋아요 상태 조회", description = "현재 Bearer 계정의 좋아요 여부를 반환합니다.")
    @ApiResponse(responseCode = "404", description = "게시글 없음")
    public ResponseEntity<MyLikeResponse> mine(@PathVariable Long postId,
                                               @AuthenticationPrincipal JwtPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new MyLikeResponse(communityLikeService.isLikedBy(postId, principal.id())));
    }

    public record MyLikeResponse(boolean likedByMe) {}

    @GetMapping("/count")
    @Operation(summary = "좋아요 개수 조회", description = "게시글의 전체 좋아요 개수를 반환합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 완료",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = LikeCountResponse.class))),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public LikeCountResponse count(@PathVariable Long postId) {
        return new LikeCountResponse(communityLikeService.count(postId));
    }

    public record LikeCountResponse(@Schema(description = "좋아요 개수", example = "3") long count) {
    }
}
