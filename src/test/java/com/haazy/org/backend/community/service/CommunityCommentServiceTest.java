package com.haazy.org.backend.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityCommentDto.Response;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.community.entity.CommunityComment;
import com.haazy.org.backend.community.entity.CommunityPost;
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

    @Mock
    private UserRepository users;

    private CommunityCommentService communityCommentService;

    @BeforeEach
    void setUp() {
        communityCommentService = new CommunityCommentService(
                communityCommentRepository,
                communityPostRepository,
                new CommunityAuthors(users)
        );
    }

    @Test
    void createsCommentForExistingPost() {
        lockVisiblePost(10L);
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
        when(communityPostRepository.lock(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                communityCommentService.create(99L, 3L, new Request("댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void returnsCommentsInRepositoryOrder() {
        when(communityPostRepository.existsByIdAndHiddenFalse(10L)).thenReturn(true);
        when(communityCommentRepository.findAllByPostIdOrderByCreatedAtAscIdAsc(10L))
                .thenReturn(List.of(
                        comment(1L, 10L, 3L, "첫 댓글"),
                        reply(2L, 10L, 1L, 4L, "대댓글")
                ));

        List<Response> responses = communityCommentService.findAll(10L);

        assertThat(responses).extracting(Response::content)
                .containsExactly("첫 댓글", "대댓글");
        assertThat(responses).extracting(Response::parentId)
                .containsExactly(null, 1L);
    }

    @Test
    void createsReplyForTopLevelComment() {
        lockVisiblePost(10L);
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "댓글")));
        when(communityCommentRepository.save(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Response response = communityCommentService.createReply(
                10L, 1L, 4L, new Request("  대댓글  "));

        assertThat(response.parentId()).isEqualTo(1L);
        assertThat(response.authorId()).isEqualTo(4L);
        assertThat(response.content()).isEqualTo("대댓글");
    }

    @Test
    void rejectsReplyToReply() {
        lockVisiblePost(10L);
        when(communityCommentRepository.findById(2L))
                .thenReturn(Optional.of(reply(2L, 10L, 1L, 4L, "대댓글")));

        assertThatThrownBy(() -> communityCommentService.createReply(
                10L, 2L, 3L, new Request("또 다른 답글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void rejectsReplyToCommentOnDifferentPost() {
        lockVisiblePost(11L);
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "댓글")));

        assertThatThrownBy(() -> communityCommentService.createReply(
                11L, 1L, 4L, new Request("대댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void rejectsReplyForMissingPost() {
        when(communityPostRepository.lock(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> communityCommentService.createReply(
                99L, 1L, 4L, new Request("대댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(communityCommentRepository);
    }

    @Test
    void returnsRepliesForComment() {
        when(communityPostRepository.existsByIdAndHiddenFalse(10L)).thenReturn(true);
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "댓글")));
        when(communityCommentRepository.findAllByPostIdAndParentIdOrderByCreatedAtAscIdAsc(10L, 1L))
                .thenReturn(List.of(reply(2L, 10L, 1L, 4L, "대댓글")));

        List<Response> responses = communityCommentService.findReplies(10L, 1L);

        assertThat(responses).extracting(Response::content).containsExactly("대댓글");
        assertThat(responses).extracting(Response::parentId).containsExactly(1L);
    }

    @Test
    void onlyAuthorCanUpdateComment() {
        lockVisiblePost(10L);
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "기존 댓글")));

        assertThatThrownBy(() ->
                communityCommentService.update(10L, 1L, 4L, new Request("수정 댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void authorCanUpdateComment() {
        lockVisiblePost(10L);
        CommunityComment comment = comment(1L, 10L, 3L, "기존 댓글");
        when(communityCommentRepository.findById(1L)).thenReturn(Optional.of(comment));

        Response response = communityCommentService.update(10L, 1L, 3L, new Request("  수정 댓글  "));

        assertThat(response.content()).isEqualTo("수정 댓글");
        assertThat(comment.getContent()).isEqualTo("수정 댓글");
    }

    @Test
    void rejectsCommentOnDifferentPost() {
        lockVisiblePost(11L);
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "댓글")));

        assertThatThrownBy(() ->
                communityCommentService.update(11L, 1L, 3L, new Request("수정 댓글")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void rejectsMissingComment() {
        lockVisiblePost(10L);
        when(communityCommentRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> communityCommentService.delete(10L, 99L, 3L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void onlyAuthorCanDeleteComment() {
        lockVisiblePost(10L);
        when(communityCommentRepository.findById(1L))
                .thenReturn(Optional.of(comment(1L, 10L, 3L, "댓글")));

        assertThatThrownBy(() -> communityCommentService.delete(10L, 1L, 4L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(communityCommentRepository, never()).delete(any());
    }

    @Test
    void onlyReplyAuthorCanDeleteReply() {
        lockVisiblePost(10L);
        when(communityCommentRepository.findById(2L))
                .thenReturn(Optional.of(reply(2L, 10L, 1L, 4L, "대댓글")));

        assertThatThrownBy(() -> communityCommentService.deleteReply(10L, 1L, 2L, 3L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(communityCommentRepository, never()).delete(any());
    }

    @Test
    void rejectsReplyUnderDifferentParent() {
        lockVisiblePost(10L);
        when(communityCommentRepository.findById(2L))
                .thenReturn(Optional.of(reply(2L, 10L, 1L, 4L, "대댓글")));

        assertThatThrownBy(() -> communityCommentService.deleteReply(10L, 3L, 2L, 4L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(communityCommentRepository, never()).delete(any());
    }

    @Test
    void replyAuthorCanDeleteReply() {
        lockVisiblePost(10L);
        CommunityComment reply = reply(2L, 10L, 1L, 4L, "대댓글");
        when(communityCommentRepository.findById(2L)).thenReturn(Optional.of(reply));

        communityCommentService.deleteReply(10L, 1L, 2L, 4L);

        verify(communityCommentRepository).delete(reply);
    }

    @Test
    void authorCanDeleteComment() {
        lockVisiblePost(10L);
        CommunityComment comment = comment(1L, 10L, 3L, "댓글");
        when(communityCommentRepository.findById(1L)).thenReturn(Optional.of(comment));

        communityCommentService.delete(10L, 1L, 3L);

        verify(communityCommentRepository).deleteAllByParentId(1L);
        verify(communityCommentRepository).delete(comment);
    }

    private CommunityComment reply(Long id, Long postId, Long parentId, Long authorId,
                                   String content) {
        return CommunityComment.builder()
                .id(id)
                .postId(postId)
                .parentId(parentId)
                .authorId(authorId)
                .content(content)
                .createdAt(LocalDateTime.of(2026, 9, 15, 20, 0))
                .build();
    }

    private void lockVisiblePost(Long id) {
        when(communityPostRepository.lock(id)).thenReturn(Optional.of(CommunityPost.builder().build()));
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
