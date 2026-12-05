package com.haazy.org.backend.notice.repository;

import com.haazy.org.backend.notice.dto.NoticeDto.Summary;
import com.haazy.org.backend.notice.entity.Notice;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NoticeRepository extends JpaRepository<Notice, Long> {
    Page<Summary> findAllProjectedBy(Pageable pageable);
}
