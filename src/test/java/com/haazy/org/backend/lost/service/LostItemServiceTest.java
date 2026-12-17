package com.haazy.org.backend.lost.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.lost.dto.LostItemDto.CreateRequest;
import com.haazy.org.backend.lost.dto.LostItemDto.CategoryResponse;
import com.haazy.org.backend.lost.dto.LostItemDto.Response;
import com.haazy.org.backend.lost.dto.LostItemDto.UpdateRequest;
import com.haazy.org.backend.lost.entity.LostItem;
import com.haazy.org.backend.lost.entity.LostItemStatus;
import com.haazy.org.backend.lost.entity.LostItemType;
import com.haazy.org.backend.lost.repository.LostCategoryRepository;
import com.haazy.org.backend.lost.repository.LostCategoryRepository.LostCategoryView;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.lost.repository.LostItemPhotoRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LostItemServiceTest {

    @Mock
    private LostItemRepository lostItemRepository;

    @Mock
    private LostCategoryRepository lostCategoryRepository;

    @Mock
    private LostItemPhotoRepository photos;

    private LostItemService service;

    @BeforeEach
    void setUp() {
        service = new LostItemService(lostItemRepository, lostCategoryRepository, photos, org.mockito.Mockito.mock(com.haazy.org.backend.user.repository.UserRepository.class));
    }

    @Test
    void createsLostItemWithSearchingStatus() {
        when(lostCategoryRepository.existsByIdAndTypeIgnoreCase(1L, "LOST")).thenReturn(true);
        when(lostItemRepository.save(any(LostItem.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Response response = service.create(7L, createRequest(LostItemType.LOST));

        assertThat(response.authorId()).isEqualTo(7L);
        assertThat(response.status()).isEqualTo(LostItemStatus.SEARCHING);
        assertThat(response.title()).isEqualTo("검은색 지갑");
        assertThat(response.location()).isEqualTo("본관 1층");
        assertThat(response.characteristics()).isNull();
    }

    @Test
    void returnsLostCategories() {
        LostCategoryView category = org.mockito.Mockito.mock(LostCategoryView.class);
        when(category.getId()).thenReturn(9L);
        when(category.getName()).thenReturn("전자기기");
        when(lostCategoryRepository.findAllByTypeIgnoreCaseOrderByIdAsc("LOST"))
                .thenReturn(List.of(category));

        List<CategoryResponse> response = service.findCategories();

        assertThat(response).containsExactly(new CategoryResponse(9L, "전자기기"));
    }

    @Test
    void createsFoundItemWithKeepingStatus() {
        when(lostCategoryRepository.existsByIdAndTypeIgnoreCase(1L, "LOST")).thenReturn(true);
        when(lostItemRepository.save(any(LostItem.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Response response = service.create(7L, createRequest(LostItemType.FOUND));

        assertThat(response.status()).isEqualTo(LostItemStatus.KEEPING);
    }

    @Test
    void rejectsUnknownCategory() {
        when(lostCategoryRepository.existsByIdAndTypeIgnoreCase(99L, "LOST")).thenReturn(false);
        CreateRequest request = new CreateRequest(
                LostItemType.LOST, 99L, "지갑", "내용", "본관",
                LocalDate.of(2026, 10, 13), null, null
        );

        assertThatThrownBy(() -> service.create(7L, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.CATEGORY_NOT_FOUND));
        verify(lostItemRepository, never()).save(any());
    }

    @Test
    void authorCanUpdateItem() {
        LostItem item = item(10L, 7L, LostItemType.LOST, LostItemStatus.SEARCHING);
        when(lostItemRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(item));
        when(lostCategoryRepository.existsByIdAndTypeIgnoreCase(2L, "LOST")).thenReturn(true);

        Response response = service.update(10L, 7L, new UpdateRequest(
                LostItemType.FOUND, 2L, "습득한 지갑", "수정 내용", "운동장",
                LocalDate.of(2026, 10, 12), LocalTime.of(14, 30), "학생증 포함"
        ));

        assertThat(response.type()).isEqualTo(LostItemType.FOUND);
        assertThat(response.status()).isEqualTo(LostItemStatus.KEEPING);
        assertThat(response.categoryId()).isEqualTo(2L);
        assertThat(response.title()).isEqualTo("습득한 지갑");
    }

    @Test
    void nonAuthorCannotUpdateItem() {
        LostItem item = item(10L, 7L, LostItemType.LOST, LostItemStatus.SEARCHING);
        when(lostItemRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.update(10L, 8L, updateRequest()))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.LOST_ITEM_ACCESS_DENIED));
        verify(lostCategoryRepository, never()).existsByIdAndTypeIgnoreCase(any(), any());
    }

    @Test
    void missingItemReturnsNotFound() {
        when(lostItemRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById(99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.LOST_ITEM_NOT_FOUND));
    }

    @Test
    void authorCanDeleteItem() {
        LostItem item = item(10L, 7L, LostItemType.LOST, LostItemStatus.SEARCHING);
        when(lostItemRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(item));

        service.delete(10L, 7L);

        verify(lostItemRepository).delete(item);
    }

    @Test
    void nonAuthorCannotDeleteItem() {
        LostItem item = item(10L, 7L, LostItemType.LOST, LostItemStatus.SEARCHING);
        when(lostItemRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.delete(10L, 8L))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.LOST_ITEM_ACCESS_DENIED));
        verify(lostItemRepository, never()).delete(any());
    }

    private CreateRequest createRequest(LostItemType type) {
        return new CreateRequest(
                type, 1L, "  검은색 지갑  ", "  학생증이 들어 있습니다.  ", "  본관 1층  ",
                LocalDate.of(2026, 10, 13), LocalTime.of(15, 30), "   "
        );
    }

    private UpdateRequest updateRequest() {
        return new UpdateRequest(
                LostItemType.LOST, 1L, "수정 제목", "수정 내용", "본관",
                LocalDate.of(2026, 10, 13), null, null
        );
    }

    private LostItem item(
            Long id,
            Long authorId,
            LostItemType type,
            LostItemStatus status
    ) {
        LocalDateTime now = LocalDateTime.of(2026, 10, 13, 17, 0);
        return LostItem.builder()
                .id(id)
                .authorId(authorId)
                .categoryId(1L)
                .type(type)
                .status(status)
                .title("기존 제목")
                .content("기존 내용")
                .location("본관")
                .occurredDate(LocalDate.of(2026, 10, 13))
                .createdAt(now)
                .updatedAt(now)
                .build();
    }
}
