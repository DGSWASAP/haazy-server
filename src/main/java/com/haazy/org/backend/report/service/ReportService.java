package com.haazy.org.backend.report.service;

import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.report.dto.ReportDto.*;
import com.haazy.org.backend.report.entity.Report;
import com.haazy.org.backend.report.entity.Report.Status;
import com.haazy.org.backend.report.repository.ReportRepository;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ReportService {
    private final ReportRepository reports;
    private final UserRepository users;
    private final ReportTargetResolver targets;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Response create(Long reporter, CreateRequest request) {
        if (request.requestId() == null
                || request.targetType() == null
                || request.targetId() == null
                || request.targetId() < 1
                || request.reason() == null
                || request.reason().isBlank()
                || request.reason().length() > 1000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        users.findByIdForUpdate(reporter)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        String key = request.requestId().toString();
        String reason = request.reason().strip();
        var previous = reports.findByReporterIdAndRequestId(reporter, key);
        if (previous.isPresent()) {
            var report = previous.get();
            if (report.getTargetType() != request.targetType()
                    || !report.getTargetId().equals(request.targetId())
                    || !report.getReason().equals(reason)) {
                throw new BusinessException(ErrorCode.REPORT_REQUEST_CONFLICT);
            }
            return Response.from(report);
        }
        var target = targets.reportable(request.targetType(), request.targetId(), reporter);
        var report =
                new Report(
                        reporter,
                        key,
                        request.targetType(),
                        request.targetId(),
                        target.authorId(),
                        target.containerId(),
                        reason,
                        clock.instant().truncatedTo(ChronoUnit.MICROS));
        return Response.from(reports.saveAndFlush(report));
    }

    @Transactional(readOnly = true)
    public PageResponse<Response> mine(Long reporter, int page, int size) {
        return PageResponse.from(
                reports.findByReporterId(reporter, PageResponse.newest(page, size))
                        .map(Response::from));
    }

    @Transactional(readOnly = true)
    public Response own(Long reporter, Long id) {
        return reports.findByIdAndReporterId(id, reporter)
                .map(Response::from)
                .orElseThrow(this::missing);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminSummary> all(Long actor, Status status, int page, int size) {
        requireAdmin(actor);
        var paging = PageResponse.newest(page, size);
        var result =
                status == null ? reports.findAll(paging) : reports.findByStatus(status, paging);
        return PageResponse.from(result.map(AdminSummary::from));
    }

    @Transactional(readOnly = true)
    public AdminDetail detail(Long actor, Long id) {
        requireAdmin(actor);
        var report = reports.findById(id).orElseThrow(this::missing);
        return new AdminDetail(
                AdminSummary.from(report),
                targets.currentPreview(report.getTargetType(), report.getTargetId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminSummary process(Long actor, Long id, ProcessRequest request) {
        requireAdmin(actor);
        if (request.status() == null
                || request.status() == Status.PENDING
                || (request.resolutionNote() != null && request.resolutionNote().length() > 1000)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        String note = request.resolutionNote() == null ? "" : request.resolutionNote().strip();
        var report = reports.lock(id).orElseThrow(this::missing);
        if (report.getStatus() == Status.PENDING) {
            report.resolve(
                    request.status(), actor, note, clock.instant().truncatedTo(ChronoUnit.MICROS));
        } else if (report.getStatus() != request.status()
                || !Objects.equals(report.getResolutionNote(), note)) {
            throw new BusinessException(ErrorCode.REPORT_ALREADY_PROCESSED);
        }
        return AdminSummary.from(report);
    }

    private void requireAdmin(Long actor) {
        if (users.findById(actor).map(user -> user.getGrade() != UserGrade.ADMIN).orElse(true)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private BusinessException missing() {
        return new BusinessException(ErrorCode.REPORT_NOT_FOUND);
    }
}
