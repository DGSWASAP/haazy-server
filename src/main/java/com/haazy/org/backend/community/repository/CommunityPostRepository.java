package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityPost;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommunityPostRepository extends JpaRepository<CommunityPost, Long> {
    List<CommunityPost> findAllByHiddenFalse(Pageable pageable);

    Optional<CommunityPost> findByIdAndHiddenFalse(Long id);

    boolean existsByIdAndHiddenFalse(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CommunityPost p where p.id = :id")
    Optional<CommunityPost> lock(@Param("id") Long id);

    long countByAuthorId(Long authorId);

    long countByAuthorIdAndHiddenFalse(Long authorId);
}
