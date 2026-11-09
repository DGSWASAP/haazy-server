package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityPost;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommunityPostRepository extends JpaRepository<CommunityPost, Long> {
    long countByAuthorId(Long authorId);
}
