package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findByChatRoomIdOrderByCreatedAtAsc(Long chatRoomId);

    List<ChatMessage> findByChatRoomIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(
            Long chatRoomId, LocalDateTime cutoff);

}
