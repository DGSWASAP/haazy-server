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

    @Query("SELECT COUNT(cr) FROM ChatRoom cr JOIN cr.participants p WHERE cr.id = :roomId AND p = :email")
    long countParticipant(@Param("roomId") Long roomId, @Param("email") String email);

    /** 방 전체를 로딩하지 않고 참여 여부만 확인한다. (STOMP 프레임마다 호출되는 경로) */
    default boolean existsParticipant(Long roomId, String email) {
        return countParticipant(roomId, email) > 0;
    }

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
