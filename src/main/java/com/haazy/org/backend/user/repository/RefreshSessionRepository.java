package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.RefreshSession;
import jakarta.persistence.LockModeType;
import java.time.Instant;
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

}
