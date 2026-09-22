package com.haazy.org.backend.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityCommentDto.Response;
import com.haazy.org.backend.community.entity.CommunityComment;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class CommunityCommentServiceTest {

    @Mock
    private CommunityCommentRepository communityCommentRepository;

    @Mock
    private CommunityPostRepository communityPostRepository;

    private CommunityCommentService communityCommentService;

    @BeforeEach
    void setUp() {
        communityCommentService = new CommunityCommentService(
                communityCommentRepository,
                communityPostRepository
        );
    }

    @Test
    void createsCommentForExistingPost() {
        when(communityPostRepository.existsById(10L)).thenReturn(true);
        when(communityCommentRepository.save(org.mockito.ArgumentMatchers.any()))
                .thenReturn(comment(1L, 10L, 3L, "댓글 내용"));

        Response response = communityCommentService.create(10L, 3L, new Request("  댓글 내용  "));

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.postId()).isEqualTo(10L);
        assertThat(response.authorId()).isEqualTo(3L);
        assertThat(response.content()).isEqualTo("댓글 내용");
    }

    @Test
    void rejectsCommentForMissingPost() {
        when(communityPostRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() ->
                communityCommentService.create(99L, 3L, new Request("댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void returnsCommentsInRepositoryOrder() {
        when(communityPostRepository.existsById(10L)).thenReturn(true);
        when(communityCommentRepository.findAllByPostIdOrderByCreatedAtAsc(10L))
                .thenReturn(List.of(
                        comment(1L, 10L, 3L, "첫 댓글"),
                        comment(2L, 10L, 4L, "두 번째 댓글")
                ));

        List<Response> responses = communityCommentService.findAll(10L);

        assertThat(responses).extracting(Response::content)
                .containsExactly("첫 댓글", "두 번째 댓글");
    }

    @Test
    void onlyAuthorCanUpdateComment() {
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "기존 댓글")));

        assertThatThrownBy(() ->
                communityCommentService.update(10L, 1L, 4L, new Request("수정 댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void authorCanUpdateComment() {
        CommunityComment comment = comment(1L, 10L, 3L, "기존 댓글");
        when(communityCommentRepository.findById(1L)).thenReturn(Optional.of(comment));

        Response response = communityCommentService.update(10L, 1L, 3L, new Request("  수정 댓글  "));

        assertThat(response.content()).isEqualTo("수정 댓글");
        assertThat(comment.getContent()).isEqualTo("수정 댓글");
    }

    @Test
    void rejectsCommentOnDifferentPost() {
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "댓글")));

        assertThatThrownBy(() ->
                communityCommentService.update(11L, 1L, 3L, new Request("수정 댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void rejectsMissingComment() {
        when(communityCommentRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> communityCommentService.delete(10L, 99L, 3L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void onlyAuthorCanDeleteComment() {
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "댓글")));

        assertThatThrownBy(() -> communityCommentService.delete(10L, 1L, 4L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(communityCommentRepository, never()).delete(any());
    }

    @Test
    void authorCanDeleteComment() {
        CommunityComment comment = comment(1L, 10L, 3L, "댓글");
        when(communityCommentRepository.findById(1L)).thenReturn(Optional.of(comment));

        communityCommentService.delete(10L, 1L, 3L);

        verify(communityCommentRepository).delete(comment);
    }

    private CommunityComment comment(Long id, Long postId, Long authorId, String content) {
        return CommunityComment.builder()
                .id(id)
                .postId(postId)
                .authorId(authorId)
                .content(content)
                .createdAt(LocalDateTime.of(2026, 9, 15, 20, 0))
                .build();
    }
}
