package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatRoom;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select room from ChatRoom room where room.id = :id")
    Optional<ChatRoom> findByIdForUpdate(Long id);

    /** 특정 유저가 참여 중인 채팅방 목록 */
    @Query("SELECT cr FROM ChatRoom cr JOIN cr.participants p WHERE p = :username")
    List<ChatRoom> findAllByParticipant(@Param("username") String username);

    /**
     * 두 유저만 참여 중인 1:1 채팅방 조회.
     * SIZE(cr.participants) = 2 조건으로 그룹 방이 잘못 반환되는 버그를 방지한다.
     */
    @Query("""
            SELECT cr FROM ChatRoom cr
            WHERE :userA MEMBER OF cr.participants
              AND :userB MEMBER OF cr.participants
              AND SIZE(cr.participants) = 2
            """)
    Optional<ChatRoom> findDirectRoom(@Param("userA") String userA, @Param("userB") String userB);
}
