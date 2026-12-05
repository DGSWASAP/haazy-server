package com.haazy.org.backend.point.repository;

import com.haazy.org.backend.point.entity.PointTransaction;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PointTransactionRepository extends JpaRepository<PointTransaction, Long> {

    Page<PointTransaction> findByUser_Id(Long userId, Pageable pageable);

    Optional<PointTransaction> findByReferenceKey(String referenceKey);

    @Query("select coalesce(sum(t.amount), 0) from PointTransaction t where t.user.id = :userId")
    long balance(@Param("userId") Long userId);
}
