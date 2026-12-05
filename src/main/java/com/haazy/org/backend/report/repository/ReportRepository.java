package com.haazy.org.backend.report.repository;

import com.haazy.org.backend.report.dto.ReportDto.Response;
import com.haazy.org.backend.report.entity.Report;
import com.haazy.org.backend.report.entity.Report.Status;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

import java.util.Optional;

public interface ReportRepository extends JpaRepository<Report, Long> {
    Optional<Report> findByReporterIdAndRequestId(Long reporterId, String requestId);

    Optional<Report> findByIdAndReporterId(Long id, Long reporterId);

    Page<Response> findProjectedByReporterId(Long reporterId, Pageable page);

    Page<Report> findByStatus(Status status, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Report r where r.id = :id")
    Optional<Report> lock(Long id);
}
