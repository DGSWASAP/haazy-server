package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityPost;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommunityPostRepository extends JpaRepository<CommunityPost, Long> {
    List<CommunityPost> findAllBy(Pageable pageable);

    long countByAuthorId(Long authorId);
}
