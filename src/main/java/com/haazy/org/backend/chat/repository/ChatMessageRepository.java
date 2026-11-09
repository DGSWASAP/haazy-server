package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findByChatRoomIdOrderByCreatedAtAsc(Long chatRoomId);

    /** cutoff(초대 시각)와 같은 시각의 메시지는 초대 직전 메시지일 수 있으므로 포함하지 않는다(>). */
    List<ChatMessage> findByChatRoomIdAndCreatedAtGreaterThanOrderByCreatedAtAsc(
            Long chatRoomId, LocalDateTime cutoff);

}
