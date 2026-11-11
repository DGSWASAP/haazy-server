package com.haazy.org.backend.errand.repository;

import com.haazy.org.backend.errand.entity.ErrandReviewOpinion;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ErrandReviewOpinionRepository extends JpaRepository<ErrandReviewOpinion,Long> {
    Optional<ErrandReviewOpinion> findByAction_IdAndAuthorIdAndRequestKey(Long actionId,Long authorId,String key);
    Page<ErrandReviewOpinion> findByAction_Id(Long actionId,Pageable page);
    long countByAction_Id(Long actionId);
}
