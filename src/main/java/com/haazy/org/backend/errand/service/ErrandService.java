package com.haazy.org.backend.errand.service;

import com.haazy.org.backend.category.repository.CategoryRepository;
import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandListResponseDto;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.service.ErrandPointHoldService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
@RequiredArgsConstructor
public class ErrandService {

    private final ErrandRepository errandRepository;
    private final CategoryRepository categoryRepository;
    private final ErrandPointHoldService pointHolds;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long createErrand(Long requesterId, ErrandDto dto) {
        validateCategory(dto.getCategoryId());

        Errand errand = new Errand(
                requesterId,
                dto.getCategoryId(),
                dto.getTitle(),
                dto.getContent(),
                dto.getPrice()
        );

        Errand savedErrand = errandRepository.save(errand);
        pointHolds.reserve(savedErrand.getId());
        return savedErrand.getId();
    }

    @Transactional(readOnly = true)
    public Page<ErrandListResponseDto> getErrands(String keyword, Long categoryId, int page, int size) {
        Pageable pageable = createPageable(page, size);
        if (categoryId != null && categoryId < 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        keyword = keyword == null ? null : keyword.strip();
        Page<Errand> errands;
        boolean hasKeyword = keyword != null && !keyword.isBlank();

        if (categoryId != null && hasKeyword) {
            errands = errandRepository.searchByCategoryIdAndKeyword(categoryId, keyword, pageable);
        } else if (categoryId != null) {
            errands = errandRepository.findByCategoryId(categoryId, pageable);
        } else if (hasKeyword) {
            errands = errandRepository.findByTitleContainingIgnoreCaseOrContentContainingIgnoreCase(
                    keyword, keyword, pageable);
        } else {
            errands = errandRepository.findAll(pageable);
        }
        return errands.map(ErrandListResponseDto::from);
    }

    @Transactional(readOnly = true)
    public ErrandListResponseDto getErrand(Long errandId) {
        return ErrandListResponseDto.from(findErrand(errandId));
    }

    @Transactional(readOnly = true)
    public Page<ErrandListResponseDto> getMyErrands(Long requesterId, int page, int size) {
        Pageable pageable = createPageable(page, size);
        return errandRepository.findByRequesterId(requesterId, pageable)
                .map(ErrandListResponseDto::from);
    }

    @Transactional(readOnly = true)
    public Page<ErrandListResponseDto> getMyHistory(Long userId, int page, int size) {
        return errandRepository.findByRequesterIdOrPerformerId(userId, userId, createPageable(page, size))
                .map(ErrandListResponseDto::from);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void updateErrand(Long errandId, Long requesterId, ErrandDto dto) {
        Errand errand = findErrandForUpdate(errandId);
        validateOwnerAndEditable(errand, requesterId);
        if (dto.getCategoryId() != null) {
            validateCategory(dto.getCategoryId());
        }
        if (dto.getPrice() != null) {
            pointHolds.adjust(errandId, dto.getPrice());
        }
        errand.update(
                dto.getCategoryId() == null ? errand.getCategoryId() : dto.getCategoryId(),
                dto.getTitle() == null ? errand.getTitle() : dto.getTitle(),
                dto.isContentPresent() ? dto.getContent() : errand.getContent(),
                dto.getPrice() == null ? errand.getPrice() : dto.getPrice());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteErrand(Long errandId, Long requesterId) {
        Errand errand = findErrandForUpdate(errandId);
        validateOwnerAndEditable(errand, requesterId);
        pointHolds.release(errandId);
        errandRepository.delete(errand);
    }

    private Pageable createPageable(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        return PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
    }

    private Errand findErrand(Long errandId) {
        return errandRepository.findById(errandId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_NOT_FOUND));
    }

    private Errand findErrandForUpdate(Long errandId) {
        return errandRepository.findByIdForUpdate(errandId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_NOT_FOUND));
    }

    private void validateCategory(Long categoryId) {
        if (!categoryRepository.existsById(categoryId)) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
        }
    }

    private void validateOwnerAndEditable(Errand errand, Long requesterId) {
        if (!errand.getRequesterId().equals(requesterId)) {
            throw new BusinessException(ErrorCode.ERRAND_ACCESS_DENIED);
        }
        if (!"MATCHING".equals(errand.getStatus())) {
            throw new BusinessException(ErrorCode.ERRAND_NOT_EDITABLE);
        }
    }
}
