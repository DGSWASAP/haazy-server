package com.haazy.org.errand.repository;

import com.haazy.org.errand.entity.Errand;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ErrandRepository extends JpaRepository<Errand, Long> {
}