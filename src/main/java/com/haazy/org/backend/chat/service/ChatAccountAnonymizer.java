package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatAccountAnonymizer {

    private final ChatRoomRepository rooms;
    private final ChatMessageRepository messages;

    @Transactional(propagation = Propagation.MANDATORY)
    public void anonymize(Long userId, String email, String replacement) {
        // Account locks precede room locks in chat writes. Keep room IDs and membership intact.
        for (Long roomId : rooms.findIdsWithAccountIdentity(userId, email)) {
            rooms.findByIdForUpdate(roomId)
                    .ifPresent(room -> room.anonymizeAccount(userId, email, replacement));
        }
        messages.anonymizeSender(userId, email, replacement);
    }
}
