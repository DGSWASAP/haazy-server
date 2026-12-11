package com.haazy.org.backend.report.service;

import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatPhotoRepository;
import com.haazy.org.backend.chat.service.ChatViews;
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

import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class ReportService {
    private final ReportRepository reports;
    private final UserRepository users;
    private final ReportTargetResolver targets;
    private final Clock clock;
    private final ChatMessageRepository messages;
    private final ChatPhotoRepository photos;
    private final ChatViews chatViews;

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
                reports.findProjectedByReporterId(reporter, PageResponse.newest(page, size)));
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
        var profiles = profiles(result.getContent());
        return PageResponse.from(result.map(report -> AdminSummary.from(report, profiles)));
    }

    @Transactional(readOnly = true)
    public AdminDetail detail(Long actor, Long id) {
        requireAdmin(actor);
        var report = reports.findById(id).orElseThrow(this::missing);
        return new AdminDetail(
                AdminSummary.from(report, profiles(List.of(report))),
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
        return AdminSummary.from(report, profiles(List.of(report)));
    }

    private Map<Long, ReportProfile> profiles(List<Report> rows) {
        var ids = rows.stream().flatMap(report -> Stream.of(report.getReporterId(),
                        report.getTargetAuthorId(), report.getProcessedBy()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        return users.findAllById(ids).stream().filter(user -> !user.isWithdrawn())
                .collect(Collectors.toMap(user -> user.getId(), ReportProfile::from));
    }

    private Long reportedRoom(Long actor, Long id) {
        requireAdmin(actor);
        return reports.findById(id)
                .filter(report -> report.getTargetType() == Report.TargetType.CHAT_MESSAGE)
                .map(Report::getContainerId)
                .orElseThrow(this::missing);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReportMessage> chatMessages(Long actor, Long id, int page, int size) {
        Long roomId = reportedRoom(actor, id);
        var paging = PageResponse.newest(page, size).withSort(Sort.by("id"));
        var rows = messages.findByChatRoomId(roomId, paging);
        var content = chatViews.messages(rows.getContent()).stream().map(ReportMessage::from).toList();
        return PageResponse.from(new PageImpl<>(content, paging, rows.getTotalElements()));
    }

    @Transactional(readOnly = true)
    public byte[] chatPhoto(Long actor, Long id, Long messageId) {
        return photos.availableBytes(reportedRoom(actor, id), messageId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHAT_PHOTO_NOT_FOUND));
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
