package com.haazy.org.backend.report.service;

import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.service.ChatAccess;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.report.dto.ReportDto.TargetPreview;
import com.haazy.org.backend.report.entity.Report.TargetType;
import com.haazy.org.backend.user.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class ReportTargetResolver {
    record Target(Long authorId, Long containerId, String title, String text) {}

    private final UserRepository users;
    private final CommunityPostRepository posts;
    private final CommunityCommentRepository comments;
    private final ErrandRepository errands;
    private final LostItemRepository lostItems;
    private final ChatMessageRepository messages;
    private final ChatAccess chat;

    Target reportable(TargetType type, Long id, Long reporter) {
        Target target = find(type, id).orElseThrow(this::missing);
        Long postId = switch (type) {
            case COMMUNITY_POST -> id;
            case COMMUNITY_COMMENT -> target.containerId();
            default -> null;
        };
        if (postId != null && !posts.existsByIdAndHiddenFalse(postId)) throw missing();
        if (type == TargetType.CHAT_MESSAGE) {
            try {
                chat.visible(chat.room(target.containerId()), reporter, id);
            } catch (BusinessException denied) {
                // A private message outside the reporter's visible history uses the same 404 as a
                // missing target.
                throw missing();
            }
        }
        if (reporter.equals(target.authorId())) {
            throw new BusinessException(ErrorCode.REPORT_SELF_TARGET);
        }
        return target;
    }

    TargetPreview currentPreview(TargetType type, Long id) {
        return find(type, id)
                .map(target -> new TargetPreview(true, target.title(), preview(target.text())))
                .orElseGet(() -> new TargetPreview(false, null, null));
    }

    private Optional<Target> find(TargetType type, Long id) {
        return switch (type) {
            case USER ->
                    users.findById(id)
                            .map(
                                    user ->
                                            new Target(
                                                    user.getId(),
                                                    null,
                                                    user.getNickname(),
                                                    user.getIntroduction()));
            case COMMUNITY_POST ->
                    posts.findById(id)
                            .map(
                                    post ->
                                            new Target(
                                                    post.getAuthorId(),
                                                    null,
                                                    post.getTitle(),
                                                    post.getContent()));
            case COMMUNITY_COMMENT ->
                    comments.findById(id)
                            .filter(comment -> posts.existsById(comment.getPostId()))
                            .map(
                                    comment ->
                                            new Target(
                                                    comment.getAuthorId(),
                                                    comment.getPostId(),
                                                    null,
                                                    comment.getContent()));
            case ERRAND ->
                    errands.findById(id)
                            .map(
                                    errand ->
                                            new Target(
                                                    errand.getRequesterId(),
                                                    null,
                                                    errand.getTitle(),
                                                    errand.getContent()));
            case LOST_ITEM ->
                    lostItems
                            .findById(id)
                            .map(
                                    item ->
                                            new Target(
                                                    item.getAuthorId(),
                                                    null,
                                                    item.getTitle(),
                                                    item.getContent()));
            case CHAT_MESSAGE ->
                    messages.findById(id)
                            .map(
                                    message ->
                                            new Target(
                                                    message.getSenderId(),
                                                    message.getChatRoomId(),
                                                    message.getKind().name(),
                                                    message.getContent()));
        };
    }

    private String preview(String text) {
        if (text == null) return null;
        int limit =
                text.offsetByCodePoints(0, Math.min(500, text.codePointCount(0, text.length())));
        return text.substring(0, limit);
    }

    private BusinessException missing() {
        return new BusinessException(ErrorCode.REPORT_TARGET_NOT_FOUND);
    }
}
