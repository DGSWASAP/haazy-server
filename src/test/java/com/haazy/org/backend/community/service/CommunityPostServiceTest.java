package com.haazy.org.backend.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.category.repository.CategoryRepository;
import com.haazy.org.backend.community.dto.CommunityPostDto.CreateRequest;
import com.haazy.org.backend.community.dto.CommunityPostDto.Response;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityLikeRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class CommunityPostServiceTest {

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private CommunityPostRepository communityPostRepository;

    @Mock
    private CommunityCommentRepository communityCommentRepository;

    @Mock
    private CommunityLikeRepository communityLikeRepository;

    @Mock
    private UserRepository users;

    @Mock
    private CommunityPostPhotos photos;

    @Mock
    private TransactionTemplate transactions;

    private CommunityPostService communityPostService;

    @BeforeEach
    void setUp() {
        communityPostService = new CommunityPostService(
                categoryRepository,
                communityPostRepository,
                communityCommentRepository,
                communityLikeRepository,
                new CommunityAuthors(users),
                photos,
                transactions
        );
    }

    @Test
    void createsPostWhenCategoryExists() {
        when(categoryRepository.existsById(4L)).thenReturn(true);
        when(communityPostRepository.save(any(CommunityPost.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Response response = communityPostService.create(
                7L, new CreateRequest(4L, "  제목  ", "  내용  "));

        assertThat(response.authorId()).isEqualTo(7L);
        assertThat(response.categoryId()).isEqualTo(4L);
        assertThat(response.title()).isEqualTo("제목");
        assertThat(response.content()).isEqualTo("내용");
        assertThat(response.imageUrls()).isEmpty();
        verifyNoInteractions(photos);
    }

    @Test
    void rejectsPostWhenCategoryDoesNotExist() {
        when(categoryRepository.existsById(999L)).thenReturn(false);

        assertThatThrownBy(() -> communityPostService.create(
                7L, new CreateRequest(999L, "제목", "내용")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode())
                                .isEqualTo(HttpStatus.NOT_FOUND));

        verify(communityPostRepository, never()).save(any());
    }

    @Test
    void deletingPostDeletesCommentsAndLikesFirst() {
        CommunityPost post = post(10L, 7L);
        when(communityPostRepository.lock(10L)).thenReturn(Optional.of(post));

        communityPostService.delete(10L, 7L);

        InOrder order = inOrder(
                communityCommentRepository,
                communityLikeRepository,
                communityPostRepository
        );
        order.verify(communityCommentRepository).deleteAllByPostId(10L);
        order.verify(communityLikeRepository).deleteAllByPostId(10L);
        order.verify(communityPostRepository).delete(post);
    }

    @Test
    void nonAuthorCannotDeleteRelatedData() {
        when(communityPostRepository.lock(10L)).thenReturn(Optional.of(post(10L, 7L)));

        assertThatThrownBy(() -> communityPostService.delete(10L, 8L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode())
                                .isEqualTo(HttpStatus.FORBIDDEN));

        verifyNoInteractions(communityCommentRepository, communityLikeRepository);
        verify(communityPostRepository, never()).delete(any());
    }

    private CommunityPost post(Long id, Long authorId) {
        return CommunityPost.builder()
                .id(id)
                .authorId(authorId)
                .categoryId(4L)
                .title("제목")
                .content("내용")
                .createdAt(LocalDateTime.of(2026, 10, 13, 18, 0))
                .build();
    }
}
