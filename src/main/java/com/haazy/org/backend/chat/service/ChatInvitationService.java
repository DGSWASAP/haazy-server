package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.chat.dto.ChatRoomDto.Candidate;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.notification.entity.Notification;
import com.haazy.org.backend.notification.entity.Notification.InvitationStatus;
import com.haazy.org.backend.notification.entity.PushTypes.Kind;
import com.haazy.org.backend.notification.repository.NotificationRepository;
import com.haazy.org.backend.notification.service.PushOutbox;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class ChatInvitationService {
    private final UserRepository users;
    private final ChatAccess access;
    private final ChatMessageRepository messages;
    private final BlockService blocks;
    private final NotificationRepository notifications;
    private final PushOutbox outbox;
    private final Clock clock;

    public record Receipt(Long id, Long roomId, InvitationStatus status) {
        static Receipt of(Notification invite) {
            return new Receipt(invite.getId(), invite.getContextId(), invite.getInvitationStatus());
        }
    }

    public record Preview(String roomName, List<Candidate> members) {}

    public Receipt invite(Long roomId, Long actor, Long recipient) {
        var pair = lockPair(actor, recipient);
        var room = access.locked(roomId);
        requireInviter(room, actor);
        if (room.getMembers().containsKey(recipient))
            throw new BusinessException(ErrorCode.CHAT_INVITATION_CONFLICT);
        blocks.requireAllowed(actor, recipient);
        var previous = notifications.findByContextIdAndRecipientIdAndInvitationStatusAndExpiresAtAfterOrderByIdAsc(
                        roomId, recipient, InvitationStatus.PENDING, clock.instant()).stream()
                .filter(invite -> room.getMembers().containsKey(invite.getActorId()))
                .findFirst();
        if (previous.isPresent()) return Receipt.of(previous.get());
        requireCapacity(room);
        room.claimCreatorIfAbsent(actor, pair.actor().getEmail());
        String key = "chat-invitation:" + UUID.randomUUID();
        outbox.enqueue(key, Kind.CHAT_INVITATION, roomId, null, null, actor, List.of(recipient));
        return Receipt.of(notifications.findByEventKeyAndRecipientId(key, recipient).orElseThrow());
    }

    @Transactional(readOnly = true)
    public List<Candidate> pending(Long roomId, Long viewer) {
        var room = access.room(roomId);
        access.member(room, viewer);
        var ids = notifications.findByContextIdAndInvitationStatusAndExpiresAtAfter(
                        roomId, InvitationStatus.PENDING, clock.instant()).stream()
                .filter(invite -> room.getMembers().containsKey(invite.getActorId()))
                .map(Notification::getRecipientId)
                .filter(id -> !room.getMembers().containsKey(id))
                .distinct().toList();
        return users.findAllById(ids).stream()
                .filter(user -> !user.isWithdrawn())
                .sorted(Comparator.comparing(User::getId))
                .map(user -> new Candidate(user.getId(), user.getNickname(), user.getAvatarId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Preview preview(Long id, Long recipient) {
        var invite = location(id, recipient);
        var room = access.room(invite.getContextId());
        if (invite.getInvitationStatus() == InvitationStatus.DECLINED)
            return new Preview(room.getName(), List.of());
        if (invite.getInvitationStatus() == InvitationStatus.ACCEPTED) {
            access.member(room, recipient);
        } else if (!room.getMembers().containsKey(invite.getActorId())) {
            throw new BusinessException(ErrorCode.CHAT_INVITATION_NOT_FOUND);
        }
        var members = users.findAllById(room.getMembers().keySet()).stream()
                .filter(user -> !user.isWithdrawn())
                .sorted(java.util.Comparator.comparing(User::getId))
                .map(user -> new Candidate(user.getId(), user.getNickname(), user.getAvatarId()))
                .toList();
        return new Preview(room.getName(), members);
    }

    // The invitation lookup precedes the room lock, so the message cutoff needs a fresh read.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt decide(Long id, Long recipient, InvitationStatus decision) {
        if (decision == InvitationStatus.DECLINED)
            return resolve(locked(id, recipient), decision);
        if (decision != InvitationStatus.ACCEPTED)
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);

        var requested = location(id, recipient);
        if (requested.getInvitationStatus() != InvitationStatus.PENDING)
            return resolve(locked(id, recipient), decision);
        var pair = lockPair(requested.getActorId(), recipient);
        var room = access.locked(requested.getContextId());
        var invite = locked(id, recipient);
        if (invite.getInvitationStatus() == InvitationStatus.PENDING) {
            requireInviter(room, requested.getActorId());
            blocks.requireAllowed(requested.getActorId(), recipient);
            if (!room.getMembers().containsKey(recipient)) {
                requireCapacity(room);
                room.addMember(recipient, pair.recipient().getEmail(),
                        LocalDateTime.now().truncatedTo(ChronoUnit.MICROS), messages.lastId(room.getId()));
            }
        }
        return resolve(invite, decision);
    }

    private NotificationRepository.InvitationLocation location(Long id, Long recipient) {
        return notifications.findByIdAndRecipientIdAndInvitationStatusIsNotNull(id, recipient)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHAT_INVITATION_NOT_FOUND));
    }

    private Notification locked(Long id, Long recipient) {
        return notifications.lockInvitation(id, recipient)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHAT_INVITATION_NOT_FOUND));
    }

    private Receipt resolve(Notification invite, InvitationStatus decision) {
        var current = invite.getInvitationStatus();
        if (current == InvitationStatus.PENDING) invite.decide(decision, clock.instant());
        else if (current != decision) throw new BusinessException(ErrorCode.CHAT_INVITATION_CONFLICT);
        return Receipt.of(invite);
    }

    private void requireInviter(ChatRoom room, Long actor) {
        access.member(room, actor);
        if (!ChatRoomService.canInvite(room, actor)) throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private void requireCapacity(ChatRoom room) {
        if (room.getMembers().size() >= ChatRoomService.MAX_PARTICIPANTS)
            throw new BusinessException(ErrorCode.CHAT_INVITATION_CONFLICT);
    }

    private record Accounts(User actor, User recipient) {}

    private Accounts lockPair(Long actor, Long recipient) {
        if (actor.equals(recipient)) throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        var first = lockUser(Math.min(actor, recipient));
        var second = lockUser(Math.max(actor, recipient));
        return actor.equals(first.getId()) ? new Accounts(first, second) : new Accounts(second, first);
    }

    private User lockUser(Long id) {
        return users.findByIdForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }
}
