package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityLike;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommunityLikeRepository extends JpaRepository<CommunityLike, Long> {

    boolean existsByPostIdAndUserId(Long postId, Long userId);

    long deleteByPostIdAndUserId(Long postId, Long userId);

    long countByPostId(Long postId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM CommunityLike communityLike WHERE communityLike.postId = :postId")
    int deleteAllByPostId(@Param("postId") Long postId);
}
