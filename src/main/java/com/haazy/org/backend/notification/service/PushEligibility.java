package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.chat.repository.*;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.*;
import com.haazy.org.backend.errand.repository.*;
import com.haazy.org.backend.notification.config.PushProperties;
import com.haazy.org.backend.notification.entity.*;
import com.haazy.org.backend.notification.repository.*;
import com.haazy.org.backend.settings.service.NotificationPreferenceService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.time.*;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class PushEligibility {
    private final PushDeviceRepository devices;
    private final NotificationPreferenceService preferences;
    private final ChatRoomRepository rooms;
    private final ChatMessageRepository messages;
    private final ErrandRepository errands;
    private final ErrandActionRepository actions;
    private final ErrandApplicationRepository applications;
    private final Clock clock;
    private final PushProperties properties;
    private final BlockService blocks;

    public PushDevice device(PushDelivery delivery) {
        var event = delivery.getNotification();
        var device = devices.findById(delivery.getDeviceId()).orElse(null);
        if (device == null
                || device.getToken() == null
                || !device.getUser().getId().equals(event.getRecipientId())
                || device.getBindingVersion() != delivery.getBindingVersion()) return null;
        var session = device.getSession();
        if (!session.getExpiresAt().isAfter(clock.instant())
                || session.getSecurityVersion() != device.getUser().getSecurityVersion()
                || device.getUpdatedAt()
                        .isBefore(
                                clock.instant().minus(Duration.ofDays(properties.getStaleDays()))))
            return null;
        var category = event.getKind().category();
        var settings = preferences.permission(event.getRecipientId(), category);
        if (!settings.enabled()
                || !device.getSwitches().allows(category)
                || settings.version() != delivery.getAccountEpoch()
                || device.getSwitches().epoch(category) != delivery.getDeviceEpoch()) return null;
        return visible(event) ? device : null;
    }

    private boolean visible(Notification n) {
        if (n.getKind() == PushTypes.Kind.CHAT_INVITATION) {
            return n.getInvitationStatus() == Notification.InvitationStatus.PENDING
                    && rooms.hasMember(n.getContextId(), n.getActorId())
                    && !blocks.isBlocked(n.getActorId(), n.getRecipientId());
        }
        if (n.getKind() == PushTypes.Kind.CHAT_MESSAGE) {
            var room = rooms.findById(n.getContextId()).orElse(null);
            if (room == null) return false;
            var member = room.getMembers().get(n.getRecipientId());
            var message = messages.findById(n.getReferenceId()).orElse(null);
            return member != null
                    && message != null
                    && message.getChatRoomId().equals(room.getId())
                    && message.getRevision() == 0
                    && (room.getMembers().size() != 2
                            || !blocks.isBlocked(message.getSenderId(), n.getRecipientId()))
                    && message.getId() > member.getLastReadMessageId()
                    && member.isMessageVisible(message);
        }
        var e = errands.findById(n.getContextId()).orElse(null);
        if (e == null) return false;
        boolean party =
                e.getRequesterId().equals(n.getRecipientId())
                        || Objects.equals(e.getPerformerId(), n.getRecipientId());
        return switch (n.getKind()) {
            case ERRAND_APPLICATION ->
                    e.getRequesterId().equals(n.getRecipientId())
                            && e.isMatching()
                            && !blocks.isBlocked(n.getActorId(), n.getRecipientId())
                            && applications
                                    .findByIdAndErrand_Id(n.getReferenceId(), e.getId())
                                    .filter(a -> a.getStatus() == ApplicationStatus.APPLIED)
                                    .isPresent();
            case ERRAND_SELECTED ->
                    Objects.equals(e.getPerformerId(), n.getRecipientId())
                            && e.isInProgress();
            case ERRAND_COMPLETED -> party && e.isCompleted();
            case ERRAND_CANCELLED ->
                    e.isCancelled()
                            && (party
                                    || applications
                                            .findByErrand_IdAndApplicantIdAndStatus(
                                                    e.getId(),
                                                    n.getRecipientId(),
                                                    ApplicationStatus.REJECTED)
                                            .isPresent());
            case ERRAND_COMPLETION_REQUESTED, ERRAND_CANCELLATION_REQUESTED ->
                    party
                            && Objects.equals(e.getCurrentActionId(), n.getActionId())
                            && actions.findByIdAndErrand_Id(n.getActionId(), e.getId())
                                    .filter(
                                            a ->
                                                    a.getStatus() == ActionStatus.PENDING
                                                            && a.getDeadlineAt() != null
                                                            && a.getDeadlineAt()
                                                                    .isAfter(clock.instant()))
                                    .isPresent();
            case ERRAND_REVIEW_REQUIRED, ERRAND_REVIEW_OPINION ->
                    party
                            && e.getWorkflowStatus() == Stage.UNDER_REVIEW
                            && Objects.equals(e.getCurrentActionId(), n.getActionId());
            default -> false;
        };
    }
}
