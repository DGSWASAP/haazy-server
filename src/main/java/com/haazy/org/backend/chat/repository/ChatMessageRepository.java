package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 히스토리는 최신 → 과거 순(id 내림차순)으로 잘라서 가져온 뒤 서비스에서 오름차순으로 뒤집는다.
 * cutoff(초대 시각)와 같은 시각의 메시지는 초대 직전 메시지일 수 있으므로 포함하지 않는다(>).
 */
public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    List<ChatMessage> findByChatRoomIdOrderByIdDesc(Long chatRoomId, Pageable pageable);

    List<ChatMessage> findByChatRoomIdAndIdLessThanOrderByIdDesc(Long chatRoomId, Long beforeId, Pageable pageable);

    List<ChatMessage> findByChatRoomIdAndCreatedAtGreaterThanOrderByIdDesc(
            Long chatRoomId, LocalDateTime cutoff, Pageable pageable);

    List<ChatMessage> findByChatRoomIdAndIdLessThanAndCreatedAtGreaterThanOrderByIdDesc(
            Long chatRoomId, Long beforeId, LocalDateTime cutoff, Pageable pageable);
}
