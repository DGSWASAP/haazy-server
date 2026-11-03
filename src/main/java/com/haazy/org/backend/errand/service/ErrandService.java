package com.haazy.org.backend.errand.service;

import com.haazy.org.backend.category.repository.CategoryRepository;
import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandListResponseDto;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ErrandService {

    private final ErrandRepository errandRepository;
    private final CategoryRepository categoryRepository;

    @Transactional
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

    @Transactional
    public void updateErrand(Long errandId, Long requesterId, ErrandDto dto) {
        Errand errand = findErrand(errandId);
        validateOwnerAndEditable(errand, requesterId);
        validateCategory(dto.getCategoryId());
        errand.update(dto.getCategoryId(), dto.getTitle(), dto.getContent(), dto.getPrice());
    }

    @Transactional
    public void deleteErrand(Long errandId, Long requesterId) {
        Errand errand = findErrand(errandId);
        validateOwnerAndEditable(errand, requesterId);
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
