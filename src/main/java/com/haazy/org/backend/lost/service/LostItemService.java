package com.haazy.org.backend.lost.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.lost.dto.LostItemDto.CreateRequest;
import com.haazy.org.backend.lost.dto.LostItemDto.CategoryResponse;
import com.haazy.org.backend.lost.dto.LostItemDto.Response;
import com.haazy.org.backend.lost.dto.LostItemDto.UpdateRequest;
import com.haazy.org.backend.lost.entity.LostItem;
import com.haazy.org.backend.lost.entity.LostItemStatus;
import com.haazy.org.backend.lost.repository.LostCategoryRepository;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LostItemService {

    private static final String LOST_CATEGORY_TYPE = "LOST";

    private final LostItemRepository lostItemRepository;
    private final LostCategoryRepository lostCategoryRepository;

    @Transactional(readOnly = true)
    public List<CategoryResponse> findCategories() {
        return lostCategoryRepository.findAllByTypeIgnoreCaseOrderByIdAsc(LOST_CATEGORY_TYPE).stream()
                .map(category -> new CategoryResponse(category.getId(), category.getName()))
                .toList();
    }

    @Transactional
    public Response create(Long authorId, CreateRequest request) {
        validateCategory(request.categoryId());
        LostItem item = LostItem.builder()
                .authorId(authorId)
                .categoryId(request.categoryId())
                .type(request.type())
                .status(LostItemStatus.initialFor(request.type()))
                .title(request.title().trim())
                .content(request.content().trim())
                .location(request.location().trim())
                .occurredDate(request.occurredDate())
                .occurredTime(request.occurredTime())
                .characteristics(trimToNull(request.characteristics()))
                .build();
        return Response.from(lostItemRepository.save(item));
    }

    @Transactional(readOnly = true)
    public List<Response> findAll() {
        return lostItemRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"))
                .stream()
                .map(Response::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public Response findById(Long id) {
        return Response.from(findItem(id));
    }

    @Transactional
    public Response update(Long id, Long authorId, UpdateRequest request) {
        LostItem item = findOwnedItem(id, authorId);
        validateCategory(request.categoryId());
        item.update(
                request.type(), request.categoryId(), request.title().trim(), request.content().trim(),
                request.location().trim(), request.occurredDate(), request.occurredTime(),
                trimToNull(request.characteristics())
        );
        return Response.from(item);
    }

    @Transactional
    public void delete(Long id, Long authorId) {
        LostItem item = findOwnedItem(id, authorId);
        lostItemRepository.delete(item);
    }

    private LostItem findItem(Long id) {
        return lostItemRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOST_ITEM_NOT_FOUND));
    }

    private LostItem findOwnedItem(Long id, Long authorId) {
        LostItem item = findItem(id);
        if (!item.getAuthorId().equals(authorId)) {
            throw new BusinessException(ErrorCode.LOST_ITEM_ACCESS_DENIED);
        }
        return item;
    }

    private void validateCategory(Long categoryId) {
        if (!lostCategoryRepository.existsByIdAndTypeIgnoreCase(categoryId, LOST_CATEGORY_TYPE)) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
