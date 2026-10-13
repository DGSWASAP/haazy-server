package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityPost;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommunityPostRepository extends JpaRepository<CommunityPost, Long> {

    @Query(value = "SELECT COUNT(*) FROM categories WHERE id = :categoryId", nativeQuery = true)
    long countCategoryById(@Param("categoryId") Long categoryId);
}
