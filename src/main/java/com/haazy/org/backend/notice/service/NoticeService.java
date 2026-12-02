package com.haazy.org.backend.notice.service;

import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.notice.dto.NoticeDto.*;
import com.haazy.org.backend.notice.entity.Notice;
import com.haazy.org.backend.notice.repository.NoticeRepository;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class NoticeService {
    private final NoticeRepository notices;
    private final UserRepository users;
    private final Clock clock;

    @Transactional(readOnly = true)
    public PageResponse<Summary> list(int page, int size) {
        return PageResponse.from(notices.findAll(PageResponse.newest(page, size)).map(Summary::from));
    }

    @Transactional(readOnly = true)
    public Detail detail(Long id) {
        return Detail.from(find(id));
    }

    @Transactional
    public Detail create(Long actor, WriteRequest request) {
        requireAdmin(actor);
        String title = title(request);
        String content = content(request);
        return Detail.from(notices.saveAndFlush(new Notice(actor, title, content, now())));
    }

    @Transactional
    public Detail update(Long actor, Long id, WriteRequest request) {
        requireAdmin(actor);
        String title = title(request);
        String content = content(request);
        Notice notice = find(id);
        notice.update(title, content, now());
        return Detail.from(notice);
    }

    @Transactional
    public void delete(Long actor, Long id) {
        requireAdmin(actor);
        notices.delete(find(id));
    }

    // URL 권한(hasRole) 외에 DB의 현재 등급을 다시 확인한다. 등급이 내려간 직후의 토큰으로는 쓰지 못하게 한다.
    private void requireAdmin(Long actor) {
        if (users.findById(actor).map(user -> user.getGrade() != UserGrade.ADMIN).orElse(true)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private Notice find(Long id) {
        return notices.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND));
    }

    private static String title(WriteRequest request) {
        return required(request == null ? null : request.title(), Notice.TITLE_MAX);
    }

    private static String content(WriteRequest request) {
        return required(request == null ? null : request.content(), Notice.CONTENT_MAX);
    }

    private static String required(String value, int max) {
        String stripped = value == null ? "" : value.strip();
        if (stripped.isEmpty() || stripped.length() > max) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        return stripped;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
