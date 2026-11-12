package com.haazy.org.backend.block.service;

import com.haazy.org.backend.block.dto.BlockDto.Response;
import com.haazy.org.backend.block.entity.UserBlock;
import com.haazy.org.backend.block.repository.UserBlockRepository;
import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class BlockService {
    private final UserBlockRepository blocks;
    private final UserRepository users;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Response block(Long actor, Long target) {
        lockPair(actor, target);
        var entry =
                blocks.findByBlocker_IdAndBlocked_Id(actor, target)
                        .orElseGet(
                                () ->
                                        blocks.saveAndFlush(
                                                new UserBlock(
                                                        users.getReferenceById(actor),
                                                        users.getReferenceById(target),
                                                        clock.instant()
                                                                .truncatedTo(ChronoUnit.MICROS))));
        return Response.from(entry);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void unblock(Long actor, Long target) {
        validatePair(actor, target);
        lockUser(actor);
        if (!users.existsById(target)) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        blocks.remove(actor, target);
    }

    @Transactional(readOnly = true)
    public PageResponse<Response> mine(Long actor, int page, int size) {
        return PageResponse.from(
                blocks.findByBlocker_Id(actor, PageResponse.newest(page, size))
                        .map(Response::from));
    }

    @Transactional(readOnly = true)
    public boolean isBlocked(Long first, Long second) {
        return first != null
                && second != null
                && !first.equals(second)
                && blocks.existsBetween(first, second);
    }

    @Transactional(readOnly = true)
    public void requireAllowed(Long first, Long second) {
        if (isBlocked(first, second)) {
            throw new BusinessException(ErrorCode.INTERACTION_BLOCKED);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireMatchAllowed(Long first, Long second) {
        // Workflow callers hold the errand row before taking the same user locks as the point
        // service.
        lockPair(first, second);
        requireAllowed(first, second);
    }

    private void lockPair(Long first, Long second) {
        validatePair(first, second);
        lockUser(Math.min(first, second));
        lockUser(Math.max(first, second));
    }

    private void validatePair(Long first, Long second) {
        if (first == null || second == null || first < 1 || second < 1 || first.equals(second)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
    }

    private void lockUser(long userId) {
        users.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }
}
