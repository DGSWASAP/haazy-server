package com.haazy.org.backend.community.service;

import com.haazy.org.backend.community.entity.CommunityLike;
import com.haazy.org.backend.community.repository.CommunityLikeRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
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
        lockVisiblePost(postId);
        if (communityLikeRepository.existsByPostIdAndUserId(postId, userId)) {
            throw new ResponseStatusException(CONFLICT, "이미 좋아요한 게시글입니다.");
        }
        try {
            // 즉시 flush해 동시 요청이 유니크 제약에 걸리면 이 메서드 안에서 409로 바꾼다.
            communityLikeRepository.saveAndFlush(CommunityLike.builder()
                    .postId(postId)
                    .userId(userId)
                    .build());
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(CONFLICT, "이미 좋아요한 게시글입니다.");
        }
    }

    @Transactional
    public void unlike(Long postId, Long userId) {
        lockVisiblePost(postId);
        if (communityLikeRepository.deleteByPostIdAndUserId(postId, userId) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "좋아요 기록을 찾을 수 없습니다.");
        }
    }

    @Transactional(readOnly = true)
    public long count(Long postId) {
        validatePostExists(postId);
        return communityLikeRepository.countByPostId(postId);
    }

    @Transactional(readOnly = true)
    public boolean isLikedBy(Long postId, Long userId) {
        validatePostExists(postId);
        return communityLikeRepository.existsByPostIdAndUserId(postId, userId);
    }

    private void lockVisiblePost(Long postId) {
        communityPostRepository.lock(postId).filter(post -> !post.isHidden())
                .orElseThrow(CommunityPostService::missing);
    }

    private void validatePostExists(Long postId) {
        if (!communityPostRepository.existsByIdAndHiddenFalse(postId)) {
            throw new ResponseStatusException(NOT_FOUND, "게시글을 찾을 수 없습니다.");
        }
    }
}
