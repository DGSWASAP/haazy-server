package com.haazy.org.backend.point.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.dto.PointSummaryDto;
import com.haazy.org.backend.point.repository.PointSummaryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PointSummaryService {
    private final PointSummaryRepository summaries;

    @Transactional(readOnly = true)
    public PointSummaryDto getSummary(Long userId) {
        return summaries.snapshot(userId).map(PointSummaryDto::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }
}
