package com.haazy.org.backend.community.controller;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityCommentDto.Response;
import com.haazy.org.backend.community.service.CommunityCommentService;
import com.haazy.org.backend.security.JwtPrincipal;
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
public class CommunityCommentController {

    private final CommunityCommentService communityCommentService;

    @PostMapping
    public ResponseEntity<Response> create(
            @PathVariable Long postId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody Request request
    ) {
        return ResponseEntity.status(201)
                .body(communityCommentService.create(postId, principal.id(), request));
    }

    @GetMapping
    public List<Response> findAll(@PathVariable Long postId) {
        return communityCommentService.findAll(postId);
    }

    @PostMapping("/{commentId}/replies")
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
    public List<Response> findReplies(
            @PathVariable Long postId,
            @PathVariable Long commentId
    ) {
        return communityCommentService.findReplies(postId, commentId);
    }

    @DeleteMapping("/{commentId}/replies/{replyId}")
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
    public Response update(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody Request request
    ) {
        return communityCommentService.update(postId, commentId, principal.id(), request);
    }

    @DeleteMapping("/{commentId}")
    public ResponseEntity<Void> delete(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityCommentService.delete(postId, commentId, principal.id());
        return ResponseEntity.noContent().build();
    }
}
