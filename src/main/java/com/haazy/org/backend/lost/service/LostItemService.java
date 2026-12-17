package com.haazy.org.backend.lost.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.common.BoardLimits;
import com.haazy.org.backend.lost.dto.LostItemDto.CreateRequest;
import com.haazy.org.backend.lost.dto.LostItemDto.CategoryResponse;
import com.haazy.org.backend.lost.dto.LostItemDto.Response;
import com.haazy.org.backend.lost.dto.LostItemDto.UpdateRequest;
import com.haazy.org.backend.lost.entity.LostItem;
import com.haazy.org.backend.lost.entity.LostItemStatus;
import com.haazy.org.backend.lost.dto.LostItemPhotoDto;
import com.haazy.org.backend.lost.repository.LostCategoryRepository;
import com.haazy.org.backend.lost.repository.LostItemPhotoRepository;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import com.haazy.org.backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LostItemService {

    private static final String LOST_CATEGORY_TYPE = "LOST";

    private final LostItemRepository lostItemRepository;
    private final LostCategoryRepository lostCategoryRepository;
    private final LostItemPhotoRepository photos;
    private final UserRepository users;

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
        return Response.from(lostItemRepository.save(item), false, List.of());
    }

    @Transactional(readOnly = true)
    public List<Response> findAll(int page, int size) {
        List<LostItem> items = lostItemRepository.findAllBy(BoardLimits.page(page, size));
        if (items.isEmpty()) return List.of();
        var groupedPhotos = photos.findMetadataForItems(items.stream().map(LostItem::getId).toList()).stream()
                .collect(Collectors.groupingBy(LostItemPhotoRepository.Metadata::getLostItemId,
                        Collectors.mapping(LostItemPhotoDto.Response::from, Collectors.toList())));
        var withdrawn = users.findWithdrawnIds(items.stream().map(LostItem::getAuthorId).distinct().toList());
        return items.stream().map(item -> Response.from(item, withdrawn.contains(item.getAuthorId()),
                groupedPhotos.getOrDefault(item.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public Response findById(Long id) {
        return response(findItem(id));
    }

    @Transactional
    public Response update(Long id, Long authorId, UpdateRequest request) {
        LostItem item = findOwnedItem(id, authorId);
        if ((item.getStatus() == LostItemStatus.COMPLETED || item.getStatus() == LostItemStatus.CLOSED)
                && item.getType() != request.type()) {
            throw new BusinessException(ErrorCode.LOST_ITEM_STATE_CONFLICT);
        }
        validateCategory(request.categoryId());
        item.update(
                request.type(), request.categoryId(), request.title().trim(), request.content().trim(),
                request.location().trim(), request.occurredDate(), request.occurredTime(),
                trimToNull(request.characteristics())
        );
        lostItemRepository.flush();
        return response(item);
    }

    @Transactional
    public Response complete(Long id, Long authorId) {
        LostItem item = findOwnedItem(id, authorId);
        if (item.getStatus() == LostItemStatus.CLOSED) {
            throw new BusinessException(ErrorCode.LOST_ITEM_STATE_CONFLICT);
        }
        item.complete(LocalDateTime.now());
        lostItemRepository.flush();
        return response(item);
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
        LostItem item = lostItemRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOST_ITEM_NOT_FOUND));
        if (!item.getAuthorId().equals(authorId)) {
            throw new BusinessException(ErrorCode.LOST_ITEM_ACCESS_DENIED);
        }
        return item;
    }

    private Response response(LostItem item) {
        return Response.from(item, !users.findWithdrawnIds(List.of(item.getAuthorId())).isEmpty(),
                photos.findMetadataForItems(List.of(item.getId())).stream()
                .map(LostItemPhotoDto.Response::from).toList());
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
