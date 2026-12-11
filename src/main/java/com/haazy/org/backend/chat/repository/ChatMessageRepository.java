package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    Page<ChatMessage> findByChatRoomId(Long roomId, Pageable page);

    @Modifying
    @Query("""
            update ChatMessage m set m.sender = :replacement
            where m.senderId = :userId or lower(trim(m.sender)) = :email
            """)
    void anonymizeSender(@Param("userId") Long userId, @Param("email") String email,
                         @Param("replacement") String replacement);

    @Query("select m from ChatMessage m where m.chatRoomId=:roomId and (:beforeId is null or m.id<:beforeId) and m.id>:visibleAfter and (:cutoff is null or m.requestId is not null or m.createdAt>:cutoff) order by m.id desc")
    List<ChatMessage> legacyVisible(@Param("roomId")Long roomId,@Param("beforeId")Long beforeId,@Param("visibleAfter")long visibleAfter,@Param("cutoff")LocalDateTime cutoff,Pageable page);
    Optional<ChatMessage> findByChatRoomIdAndSenderIdAndRequestId(Long roomId,Long senderId,String requestId);
    Optional<ChatMessage> findByIdAndChatRoomId(Long id,Long roomId);
    List<ChatMessage> findByChatRoomIdAndIdIn(Long roomId, Collection<Long> ids);
    @Query("select coalesce(max(m.id),0) from ChatMessage m where m.chatRoomId=:roomId")
    long lastId(@Param("roomId")Long roomId);
    @Query("select m from ChatMessage m where m.chatRoomId=:roomId and m.id>:afterId and m.id>:visibleAfter and (:cutoff is null or m.requestId is not null or m.createdAt>:cutoff) order by m.id")
    List<ChatMessage> visible(@Param("roomId")Long roomId,@Param("afterId")long afterId,@Param("visibleAfter")long visibleAfter,@Param("cutoff")LocalDateTime cutoff,Pageable page);
    @Query("select r.id as roomId,count(m) as total from ChatRoom r join r.members member join ChatMessage m on m.chatRoomId=r.id where r.id in :ids and key(member)=:viewer and m.id>member.visibleAfterId and m.id>member.lastReadMessageId and (member.historyCutoff is null or m.requestId is not null or m.createdAt>member.historyCutoff) and (m.senderId is null or m.senderId<>:viewer) group by r.id")
    List<UnreadCount> unreadCounts(@Param("ids")Collection<Long> ids,@Param("viewer")Long viewer);
    interface UnreadCount {Long getRoomId();long getTotal();}
    List<ChatMessage> findByChatRoomIdOrderByCreatedAtAsc(Long chatRoomId);

    List<ChatMessage> findByChatRoomIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(
            Long chatRoomId, LocalDateTime cutoff);

}
