package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.chat.service.ChatRealtime.MessageCommitted;
import com.haazy.org.backend.notification.entity.PushTypes.Kind;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.*;

@Component
@RequiredArgsConstructor
public class PushEventListener {
    private final PushOutbox outbox;
    private final ChatRoomRepository rooms;

    // BEFORE_COMMIT persists the queue atomically with the business change. HTTP is only performed
    // by the worker.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void chat(MessageCommitted event) {
        var m = event.message();
        if (m.senderId() == null || m.revision() > 0) return;
        rooms.findById(m.chatRoomId())
                .ifPresent(
                        room ->
                                outbox.enqueue(
                                        "chat:message:" + m.id(),
                                        Kind.CHAT_MESSAGE,
                                        m.chatRoomId(),
                                        m.id(),
                                        null,
                                        m.senderId(),
                                        room.getMembers().keySet()));
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void errand(PushEvents.ErrandEvent event) {
        outbox.enqueue(
                event.key(),
                event.kind(),
                event.errandId(),
                event.referenceId(),
                event.actionId(),
                event.actorId(),
                event.recipients());
    }
}
