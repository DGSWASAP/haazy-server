package com.haazy.org.backend.errand.repository;

import com.haazy.org.backend.errand.entity.Errand;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ErrandRepository extends JpaRepository<Errand, Long> {
}