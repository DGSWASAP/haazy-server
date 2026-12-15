package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatRoom;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import com.haazy.org.backend.chat.entity.ChatRoom.Kind;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {

    @Query("select count(r)>0 from ChatRoom r join r.members m where r.id=:id and key(m)=:userId")
    boolean hasMember(@Param("id")Long id,@Param("userId")Long userId);

    // Historical membership survives withdrawal and admin deletion. Only current accounts get new events.
    @Query("""
            select u.id from ChatRoom room join room.members m join User u on u.id = key(m)
            where room.id = :roomId and u.withdrawnAt is null
            order by u.id
            """)
    List<Long> activeMemberIds(@Param("roomId") Long roomId);

    boolean existsByDirectKey(String directKey);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select room from ChatRoom room where room.directKey = :directKey")
    Optional<ChatRoom> lockByDirectKey(@Param("directKey") String directKey);
    @Query("select r from ChatRoom r join r.members a join r.members b where key(a)=:a and key(b)=:b and size(r.members)=2 and size(r.participants)=2 and r.kind=:kind and r.directKey is null order by r.id")
    List<ChatRoom> findLegacyDirect(@Param("a")Long a,@Param("b")Long b,@Param("kind")Kind kind,Pageable page);
    @Query("select r.id from ChatRoom r join r.members m where key(m)=:userId order by r.lastMessageId desc,r.id desc")
    Page<Long> pageForMember(@Param("userId")Long userId,Pageable page);
    @Query("select r.id from ChatRoom r join r.members m where key(m)=:userId order by r.lastMessageId desc,r.id desc")
    List<Long> idsForMember(@Param("userId")Long userId);
    @Query("select distinct r from ChatRoom r left join fetch r.members left join fetch r.participants where r.id in :ids")
    List<ChatRoom> loadMembers(@Param("ids")Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select room from ChatRoom room where room.id = :id")
    Optional<ChatRoom> findByIdForUpdate(Long id);

    @Query(value = """
            select r.id from chat_rooms r
            where r.creator_user_id = :userId or lower(trim(r.creator_email)) = :email
                or exists (select 1 from chat_room_participants p
                           where p.chat_room_id = r.id and lower(trim(p.username)) = :email)
                or exists (select 1 from chat_room_join_cutoffs c
                           where c.chat_room_id = r.id and lower(trim(c.participant_email)) = :email)
            order by r.id
            """, nativeQuery = true)
    List<Long> findIdsWithAccountIdentity(@Param("userId") Long userId, @Param("email") String email);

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
