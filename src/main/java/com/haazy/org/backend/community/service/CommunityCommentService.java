package com.haazy.org.backend.community.service;

import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityCommentDto.Response;
import com.haazy.org.backend.community.entity.CommunityComment;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CommunityCommentService {

    private final CommunityCommentRepository communityCommentRepository;
    private final CommunityPostRepository communityPostRepository;

    @Transactional
    public Response create(Long postId, Long authorId, Request request) {
        validatePostExists(postId);
        CommunityComment comment = CommunityComment.builder()
                .postId(postId)
                .authorId(authorId)
                .content(request.content().trim())
                .build();
        return Response.from(communityCommentRepository.save(comment));
    }

    @Transactional(readOnly = true)
    public List<Response> findAll(Long postId) {
        validatePostExists(postId);
        return communityCommentRepository.findAllByPostIdOrderByCreatedAtAsc(postId)
                .stream()
                .map(Response::from)
                .toList();
    }

    @Transactional
    public Response update(Long postId, Long commentId, Long authorId, Request request) {
        CommunityComment comment = getComment(postId, commentId);
        validateAuthor(comment, authorId);
        comment.update(request.content().trim());
        return Response.from(comment);
    }

    @Transactional
    public void delete(Long postId, Long commentId, Long authorId) {
        CommunityComment comment = getComment(postId, commentId);
        validateAuthor(comment, authorId);
        communityCommentRepository.delete(comment);
    }

    private CommunityComment getComment(Long postId, Long commentId) {
        CommunityComment comment = communityCommentRepository.findById(commentId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "댓글을 찾을 수 없습니다."));
        if (!comment.getPostId().equals(postId)) {
            throw new ResponseStatusException(NOT_FOUND, "댓글을 찾을 수 없습니다.");
        }
        return comment;
    }

    private void validatePostExists(Long postId) {
        if (!communityPostRepository.existsById(postId)) {
            throw new ResponseStatusException(NOT_FOUND, "게시글을 찾을 수 없습니다.");
        }
    }

    private void validateAuthor(CommunityComment comment, Long authorId) {
        if (!comment.getAuthorId().equals(authorId)) {
            throw new ResponseStatusException(FORBIDDEN, "댓글 작성자만 수정하거나 삭제할 수 있습니다.");
        }
    }
}
