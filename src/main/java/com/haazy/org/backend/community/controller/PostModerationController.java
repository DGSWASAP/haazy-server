package com.haazy.org.backend.community.controller;

import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.community.dto.PostModerationDto.*;
import com.haazy.org.backend.community.service.PostModerationService;
import com.haazy.org.backend.security.JwtPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PostModerationController {
    private static final String ADMIN = "/api/admin/community";
    private final PostModerationService moderation;

    @GetMapping("/api/users/me/community-moderation")
    public PageResponse<Notice> mine(@AuthenticationPrincipal JwtPrincipal user,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return moderation.mine(user.id(), page, size);
    }

    @GetMapping(ADMIN + "/moderation")
    public PageResponse<Review> history(@AuthenticationPrincipal JwtPrincipal user,
            @RequestParam(required = false) @Positive Long postId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return moderation.history(user.id(), postId, page, size);
    }

    @GetMapping(ADMIN + "/posts/{postId}")
    public PostReview inspect(@AuthenticationPrincipal JwtPrincipal user, @PathVariable @Positive Long postId) {
        return moderation.inspect(user.id(), postId);
    }

    @GetMapping(value = ADMIN + "/posts/{postId}/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal JwtPrincipal user,
            @PathVariable @Positive Long postId, @PathVariable @Positive Long photoId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .body(moderation.photo(user.id(), postId, photoId));
    }

    @PostMapping(ADMIN + "/posts/{postId}/moderation")
    public Review hide(@AuthenticationPrincipal JwtPrincipal user, @PathVariable @Positive Long postId,
            @Valid @RequestBody Hide request) {
        return moderation.hide(user.id(), postId, request);
    }

    @PostMapping(ADMIN + "/posts/{postId}/moderation/{actionId}/restore")
    public Review restore(@AuthenticationPrincipal JwtPrincipal user, @PathVariable @Positive Long postId,
            @PathVariable @Positive Long actionId, @Valid @RequestBody Restore request) {
        return moderation.restore(user.id(), postId, actionId, request);
    }
}
