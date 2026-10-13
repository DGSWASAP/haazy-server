package com.haazy.org.backend.community.service;

import com.haazy.org.backend.community.entity.CommunityLike;
import com.haazy.org.backend.community.repository.CommunityLikeRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@RequiredArgsConstructor
public class CommunityLikeService {

    private final CommunityLikeRepository communityLikeRepository;
    private final CommunityPostRepository communityPostRepository;

    @Transactional
    public void like(Long postId, Long userId) {
        validatePostExists(postId);
        if (communityLikeRepository.existsByPostIdAndUserId(postId, userId)) {
            throw new ResponseStatusException(CONFLICT, "이미 좋아요한 게시글입니다.");
        }
        communityLikeRepository.save(CommunityLike.builder()
                .postId(postId)
                .userId(userId)
                .build());
    }

    @Transactional
    public void unlike(Long postId, Long userId) {
        validatePostExists(postId);
        if (communityLikeRepository.deleteByPostIdAndUserId(postId, userId) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "좋아요 기록을 찾을 수 없습니다.");
        }
    }

    @Transactional(readOnly = true)
    public long count(Long postId) {
        validatePostExists(postId);
        return communityLikeRepository.countByPostId(postId);
    }

    private void validatePostExists(Long postId) {
        if (!communityPostRepository.existsById(postId)) {
            throw new ResponseStatusException(NOT_FOUND, "게시글을 찾을 수 없습니다.");
        }
    }
}
