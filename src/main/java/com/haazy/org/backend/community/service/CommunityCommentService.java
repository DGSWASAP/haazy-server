package com.haazy.org.backend.community.service;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityCommentDto.Response;
import com.haazy.org.backend.community.entity.CommunityComment;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.user.entity.User;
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
    private final CommunityAuthors authors;

    @Transactional
    public Response create(Long postId, Long authorId, Request request) {
        lockVisiblePost(postId);
        return saveComment(postId, null, authorId, request.content());
    }

    @Transactional
    public Response createReply(Long postId, Long parentId, Long authorId, Request request) {
        lockVisiblePost(postId);
        CommunityComment parent = getComment(postId, parentId);
        if (parent.getParentId() != null) {
            throw new ResponseStatusException(BAD_REQUEST, "대댓글에는 답글을 달 수 없습니다.");
        }
        return saveComment(postId, parentId, authorId, request.content());
    }

    private Response saveComment(Long postId, Long parentId, Long authorId, String content) {
        CommunityComment comment = CommunityComment.builder()
                .postId(postId)
                .parentId(parentId)
                .authorId(authorId)
                .content(content.trim())
                .build();
        return Response.from(communityCommentRepository.save(comment), authors.nickname(authorId));
    }

    @Transactional(readOnly = true)
    public List<Response> findAll(Long postId) {
        validatePostExists(postId);
        return responses(communityCommentRepository.findAllByPostIdOrderByCreatedAtAscIdAsc(postId));
    }

    @Transactional(readOnly = true)
    public List<Response> findReplies(Long postId, Long parentId) {
        validatePostExists(postId);
        getTopLevelComment(postId, parentId);
        return responses(communityCommentRepository
                .findAllByPostIdAndParentIdOrderByCreatedAtAscIdAsc(postId, parentId));
    }

    @Transactional
    public Response update(Long postId, Long commentId, Long authorId, Request request) {
        lockVisiblePost(postId);
        CommunityComment comment = getOwnedComment(postId, commentId, authorId);
        comment.update(request.content().trim());
        return Response.from(comment, authors.nickname(authorId));
    }

    @Transactional
    public void delete(Long postId, Long commentId, Long authorId) {
        lockVisiblePost(postId);
        CommunityComment comment = getOwnedComment(postId, commentId, authorId);
        communityCommentRepository.deleteAllByParentId(commentId);
        communityCommentRepository.delete(comment);
    }

    @Transactional
    public void deleteReply(Long postId, Long parentId, Long replyId, Long authorId) {
        lockVisiblePost(postId);
        CommunityComment reply = getComment(postId, replyId);
        if (!parentId.equals(reply.getParentId())) {
            throw new ResponseStatusException(NOT_FOUND, "대댓글을 찾을 수 없습니다.");
        }
        validateAuthor(reply, authorId);
        communityCommentRepository.delete(reply);
    }

    private List<Response> responses(List<CommunityComment> comments) {
        var nicknames = authors.nicknames(comments.stream().map(CommunityComment::getAuthorId));
        return comments.stream().map(comment -> Response.from(comment,
                nicknames.getOrDefault(comment.getAuthorId(), User.WITHDRAWN_NICKNAME))).toList();
    }

    private CommunityComment getTopLevelComment(Long postId, Long commentId) {
        CommunityComment comment = getComment(postId, commentId);
        if (comment.getParentId() != null) {
            throw new ResponseStatusException(NOT_FOUND, "댓글을 찾을 수 없습니다.");
        }
        return comment;
    }

    private CommunityComment getComment(Long postId, Long commentId) {
        CommunityComment comment = communityCommentRepository.findById(commentId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "댓글을 찾을 수 없습니다."));
        if (!comment.getPostId().equals(postId)) {
            throw new ResponseStatusException(NOT_FOUND, "댓글을 찾을 수 없습니다.");
        }
        return comment;
    }

    private CommunityComment getOwnedComment(Long postId, Long commentId, Long authorId) {
        CommunityComment comment = getComment(postId, commentId);
        validateAuthor(comment, authorId);
        return comment;
    }

    private void lockVisiblePost(Long postId) {
        communityPostRepository.lock(postId).filter(post -> !post.isHidden())
                .orElseThrow(CommunityPostService::missing);
    }

    private void validatePostExists(Long postId) {
        if (!communityPostRepository.existsByIdAndHiddenFalse(postId)) {
            throw new ResponseStatusException(NOT_FOUND, "게시글을 찾을 수 없습니다.");
        }
    }

    private void validateAuthor(CommunityComment comment, Long authorId) {
        if (!comment.getAuthorId().equals(authorId)) {
            throw new ResponseStatusException(FORBIDDEN, "댓글 작성자만 수정하거나 삭제할 수 있습니다.");
        }
    }
}
