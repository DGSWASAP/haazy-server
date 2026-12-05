package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.RefreshSession;
import com.haazy.org.backend.user.entity.User;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshSessionRepository extends JpaRepository<RefreshSession, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshSession> findByTokenHash(String tokenHash);

    @Query("""
            select token.session.id from ConsumedRefreshToken token
            where token.tokenHash = :hash and token.expiresAt > :now
            """)
    Optional<Long> findSessionIdByConsumedHash(@Param("hash") String hash, @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<RefreshSession> findByUser_IdAndSecurityVersionAndExpiresAtAfterOrderByIdAsc(
            Long userId, long securityVersion, Instant now);

    @Modifying
    @Query("delete from RefreshSession session where session.user.id = :userId")
    void deleteByUser_Id(@Param("userId") Long userId);

    @Modifying
    @Query("""
            delete from RefreshSession session
            where session.expiresAt <= :now or exists (
                select u.id from User u
                where u.id = session.user.id and u.securityVersion <> session.securityVersion
            )
            """)
    int deleteExpiredOrInvalidated(@Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select session from RefreshSession session where session.id = :id")
    Optional<RefreshSession> findByIdForUpdate(Long id);

    boolean existsByIdAndUser_IdAndExpiresAtAfter(Long id, Long userId, Instant now);

    @Query("""
            select u from RefreshSession s join s.user u
            where s.id = :sessionId and u.id = :userId and s.expiresAt > :now
            """)
    Optional<User> findUserWithActiveSession(@Param("sessionId") Long sessionId,
                                           @Param("userId") Long userId,
                                           @Param("now") Instant now);

    /** 채팅 소켓 재검증용: 주어진 세션 중 아직 만료되지 않은 세션 id만 배치로 조회한다. */
    @Query("select s.id from RefreshSession s where s.id in :ids and s.expiresAt > :now")
    List<Long> findActiveIds(@Param("ids") Collection<Long> ids, @Param("now") Instant now);

}
