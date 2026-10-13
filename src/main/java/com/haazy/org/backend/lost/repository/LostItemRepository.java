package com.haazy.org.backend.lost.repository;

import com.haazy.org.backend.lost.entity.LostItem;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LostItemRepository extends JpaRepository<LostItem, Long> {
}
