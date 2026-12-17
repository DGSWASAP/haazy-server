package com.haazy.org.backend.errand.repository;

import com.haazy.org.backend.errand.entity.Errand;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface ErrandRepository extends JpaRepository<Errand, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Errand e where e.id=:id")
    Optional<Errand> findByIdForUpdate(@Param("id") Long id);

    Page<Errand> findByCategoryId(Long categoryId, Pageable pageable);

    Page<Errand> findByTitleContainingIgnoreCaseOrContentContainingIgnoreCase(
            String titleKeyword,
            String contentKeyword,
            Pageable pageable
    );

    @Query("""
            SELECT e FROM Errand e
            WHERE e.categoryId = :categoryId
              AND (LOWER(e.title) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(e.content) LIKE LOWER(CONCAT('%', :keyword, '%')))
            """)
    Page<Errand> searchByCategoryIdAndKeyword(
            @Param("categoryId") Long categoryId,
            @Param("keyword") String keyword,
            Pageable pageable
    );

    @Query("""
            select e.id as id, e.status as status, e.requesterId as requesterId, e.performerId as performerId,
                   e.workflowStatus as stage, e.currentActionId as actionId from Errand e
            where (e.requesterId = :userId or e.performerId = :userId)
              and e.status not in ('COMPLETED', 'CANCELLED') order by e.id
            """)
    List<OpenErrand> findOpenForUser(@Param("userId") Long userId);

    interface OpenErrand {
        Long getId();
        Long getRequesterId();
        Long getPerformerId();
        Long getActionId();
        String getStatus();
        com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.Stage getStage();
    }

    Page<Errand> findByRequesterId(Long requesterId, Pageable pageable);

    Page<Errand> findByRequesterIdOrPerformerId(Long requesterId, Long performerId, Pageable pageable);

    long countByPerformerIdAndStatus(Long performerId, String status);

    Page<Errand> findByRequesterIdAndStatus(Long requesterId, String status, Pageable pageable);
}
