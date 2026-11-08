package com.haazy.org.backend.lost.repository;

import com.haazy.org.backend.lost.entity.LostItem;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LostItemRepository extends JpaRepository<LostItem, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select item from LostItem item where item.id = :id")
    Optional<LostItem> findByIdForUpdate(@Param("id") Long id);
}
