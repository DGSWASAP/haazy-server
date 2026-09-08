package com.haazy.org.backend.community.controller;

import com.haazy.org.backend.community.service.CommunityLikeService;
import com.haazy.org.backend.user.security.JwtPrincipal;
import lombok.RequiredArgsConstructor;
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
public class CommunityLikeController {

    private final CommunityLikeService communityLikeService;

    @PostMapping
    public ResponseEntity<Void> like(
            @PathVariable Long postId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityLikeService.like(postId, principal.id());
        return ResponseEntity.status(201).build();
    }

    @DeleteMapping
    public ResponseEntity<Void> unlike(
            @PathVariable Long postId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityLikeService.unlike(postId, principal.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/count")
    public LikeCountResponse count(@PathVariable Long postId) {
        return new LikeCountResponse(communityLikeService.count(postId));
    }

    public record LikeCountResponse(long count) {
    }
}
