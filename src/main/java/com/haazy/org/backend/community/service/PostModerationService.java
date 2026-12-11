package com.haazy.org.backend.community.service;

import static org.springframework.http.HttpStatus.*;

import com.haazy.org.backend.common.api.PageResponse;
import com.haazy.org.backend.community.dto.PostModerationDto.*;
import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.entity.PostModeration;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.community.repository.CommunityPostPhotoRepository;
import com.haazy.org.backend.community.repository.PostModerationRepository;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PostModerationService {
    private final CommunityPostRepository posts;
    private final CommunityPostPhotoRepository photos;
    private final PostModerationRepository actions;
    private final UserRepository users;
    private final Clock clock;

    @Transactional(readOnly = true)
    public PageResponse<Notice> mine(Long author, int page, int size) {
        return PageResponse.from(actions.findByAuthorId(author, PageResponse.newest(page, size))
                .map(Notice::from));
    }

    @Transactional(readOnly = true)
    public PageResponse<Review> history(Long actor, Long postId, int page, int size) {
        requireAdmin(actor);
        var paging = PageResponse.newest(page, size);
        var results = postId == null ? actions.findAll(paging) : actions.findByPostId(postId, paging);
        var restoreCandidates = posts.findAllById(results.getContent().stream()
                .filter(action -> action.getRestoredAt() == null)
                .map(PostModeration::getPostId).distinct().toList())
                .stream().filter(CommunityPost::isHidden).map(CommunityPost::getId).toList();
        return PageResponse.from(results.map(action -> review(action,
                restoreCandidates.contains(action.getPostId()))));
    }

    @Transactional(readOnly = true)
    public PostReview inspect(Long actor, Long postId) {
        requireAdmin(actor);
        var post = posts.findById(postId).orElseThrow(CommunityPostService::missing);
        var photoIds = photos.findIdsForPosts(List.of(postId)).stream()
                .map(CommunityPostPhotoRepository.PhotoId::getPhotoId).toList();
        return new PostReview(post.getTitle(), post.getContent(), post.isHidden(), photoIds);
    }

    @Transactional(readOnly = true)
    public byte[] photo(Long actor, Long postId, Long photoId) {
        requireAdmin(actor);
        return photos.findByIdAndPost_Id(photoId, postId)
                .orElseThrow(CommunityPostService::missing).getImageBytes();
    }

    @Transactional
    public Review hide(Long actor, Long postId, Hide request) {
        requireAdminForWrite(actor);
        var post = posts.lock(postId).orElseThrow(CommunityPostService::missing);
        String rule = request.rule().strip();
        String reason = request.reason().strip();
        String requestId = request.requestId().toString();
        var previous = actions.findByHiddenByAndRequestId(actor, requestId);
        if (previous.isPresent()) {
            var action = previous.get();
            if (!postId.equals(action.getPostId()) || !rule.equals(action.getRule())
                    || !reason.equals(action.getReason())) {
                throw new ResponseStatusException(CONFLICT, "같은 요청 번호에 다른 조치를 등록할 수 없습니다.");
            }
            return review(action, post.isHidden());
        }
        if (post.isHidden()) {
            throw new ResponseStatusException(CONFLICT, "이미 숨긴 게시글입니다. 최신 조치 내역을 확인해주세요.");
        }
        post.setHidden(true);
        var action = actions.save(new PostModeration(post, requestId, rule, reason, actor,
                clock.instant().truncatedTo(ChronoUnit.MICROS)));
        return review(action, true);
    }

    @Transactional
    public Review restore(Long actor, Long postId, Long actionId, Restore request) {
        requireAdminForWrite(actor);
        var post = posts.lock(postId).orElseThrow(CommunityPostService::missing);
        var action = actions.findFirstByPostIdOrderByIdDesc(postId).orElseThrow(() ->
                new ResponseStatusException(CONFLICT, "복구 가능한 조치가 없습니다."));
        if (!action.getId().equals(actionId)) {
            throw new ResponseStatusException(CONFLICT, "게시글 조치가 변경되었습니다. 최신 내역을 확인해주세요.");
        }
        if (action.getRestoredAt() == null) {
            post.setHidden(false);
            action.restore(actor, request.reason().strip(), clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
        return review(action, false);
    }

    private Review review(PostModeration action, boolean hidden) {
        return new Review(Notice.from(action), action.getHiddenBy(), action.getRestoredBy(),
                hidden && action.getRestoredAt() == null);
    }

    private void requireAdmin(Long actor) {
        if (users.findById(actor).filter(user -> !user.isWithdrawn()
                && user.getGrade() == UserGrade.ADMIN).isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN, "관리자 권한이 필요합니다.");
        }
    }

    private void requireAdminForWrite(Long actor) {
        if (users.findByIdForUpdate(actor).filter(user -> user.getGrade() == UserGrade.ADMIN).isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN, "관리자 권한이 필요합니다.");
        }
    }
}
