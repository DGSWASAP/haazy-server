package com.haazy.org.backend.notice.repository;

import com.haazy.org.backend.notice.entity.Notice;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NoticeRepository extends JpaRepository<Notice, Long> {}
