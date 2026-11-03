package com.haazy.org.backend.point.repository;

import com.haazy.org.backend.point.entity.PointTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PointTransactionRepository extends JpaRepository<PointTransaction, Long> {

    Page<PointTransaction> findByUser_Id(Long userId, Pageable pageable);
}
