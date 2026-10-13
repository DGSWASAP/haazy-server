package com.haazy.org.backend.community.controller;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityCommentDto.Response;
import com.haazy.org.backend.community.service.CommunityCommentService;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/community/posts/{postId}/comments")
@RequiredArgsConstructor
@Tag(name = "커뮤니티 댓글", description = "댓글·대댓글 API. 모든 요청에 Bearer JWT가 필요합니다.")
public class CommunityCommentController {

    private final CommunityCommentService communityCommentService;

    @PostMapping
    @Operation(summary = "댓글 작성", description = "게시글에 최상위 댓글을 작성합니다. 작성자는 JWT에서 확인합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "작성 완료",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "댓글 내용이 잘못됨"),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public ResponseEntity<Response> create(
            @PathVariable Long postId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody Request request
    ) {
        return ResponseEntity.status(201)
                .body(communityCommentService.create(postId, principal.id(), request));
    }

    @GetMapping
    @Operation(summary = "게시글 댓글 전체 조회", description = "댓글과 대댓글을 작성 순서로 모두 반환합니다. parentId가 null이면 최상위 댓글입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 완료",
                    content = @Content(mediaType = "application/json",
                            array = @ArraySchema(schema = @Schema(implementation = Response.class)))),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public List<Response> findAll(@PathVariable Long postId) {
        return communityCommentService.findAll(postId);
    }

    @PostMapping("/{commentId}/replies")
    @Operation(summary = "대댓글 작성", description = "최상위 댓글에만 한 단계 대댓글을 작성할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "작성 완료",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "내용이 잘못됐거나 대댓글에 답글을 시도함"),
            @ApiResponse(responseCode = "404", description = "게시글 또는 부모 댓글 없음")
    })
    public ResponseEntity<Response> createReply(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody Request request
    ) {
        return ResponseEntity.status(201)
                .body(communityCommentService.createReply(postId, commentId, principal.id(), request));
    }

    @GetMapping("/{commentId}/replies")
    @Operation(summary = "대댓글 조회", description = "지정한 최상위 댓글의 대댓글을 작성 순서로 반환합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 완료",
                    content = @Content(mediaType = "application/json",
                            array = @ArraySchema(schema = @Schema(implementation = Response.class)))),
            @ApiResponse(responseCode = "404", description = "게시글 또는 부모 댓글 없음")
    })
    public List<Response> findReplies(
            @PathVariable Long postId,
            @PathVariable Long commentId
    ) {
        return communityCommentService.findReplies(postId, commentId);
    }

    @DeleteMapping("/{commentId}/replies/{replyId}")
    @Operation(summary = "대댓글 삭제", description = "대댓글 작성자만 삭제할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "삭제 완료"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "대댓글이 없거나 부모 댓글이 일치하지 않음")
    })
    public ResponseEntity<Void> deleteReply(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @PathVariable Long replyId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityCommentService.deleteReply(postId, commentId, replyId, principal.id());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{commentId}")
    @Operation(summary = "댓글 또는 대댓글 수정", description = "해당 댓글의 작성자만 내용을 수정할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정 완료",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "내용이 잘못됨"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "댓글 없음")
    })
    public Response update(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody Request request
    ) {
        return communityCommentService.update(postId, commentId, principal.id(), request);
    }

    @DeleteMapping("/{commentId}")
    @Operation(summary = "댓글 또는 대댓글 삭제", description = "해당 댓글의 작성자만 삭제할 수 있습니다. 최상위 댓글 삭제 시 대댓글도 함께 삭제됩니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "삭제 완료"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "댓글 없음")
    })
    public ResponseEntity<Void> delete(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityCommentService.delete(postId, commentId, principal.id());
        return ResponseEntity.noContent().build();
    }
}
