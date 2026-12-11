package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.PostModeration;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostModerationRepository extends JpaRepository<PostModeration, Long> {
    Page<PostModeration> findByAuthorId(Long authorId, Pageable pageable);
    Page<PostModeration> findByPostId(Long postId, Pageable pageable);
    Optional<PostModeration> findByHiddenByAndRequestId(Long actorId, String requestId);
    Optional<PostModeration> findFirstByPostIdOrderByIdDesc(Long postId);
}
