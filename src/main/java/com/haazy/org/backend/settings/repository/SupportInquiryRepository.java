package com.haazy.org.backend.settings.repository;

import com.haazy.org.backend.settings.entity.SupportInquiry;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportInquiryRepository extends JpaRepository<SupportInquiry, Long> {
  Optional<SupportInquiry> findByUserIdAndRequestId(Long userId, String requestId);

  Optional<SupportInquiry> findByIdAndUserId(Long id, Long userId);

  Page<SupportInquiry> findByUserId(Long userId, Pageable pageable);

  long countByUserIdAndCreatedAtAfter(Long userId, LocalDateTime after);
}
