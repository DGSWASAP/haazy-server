package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.RefreshSession;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface RefreshSessionRepository extends JpaRepository<RefreshSession, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshSession> findByTokenHash(String tokenHash);

    @Query("select token.session.id from ConsumedRefreshToken token where token.tokenHash = :hash")
    Optional<Long> findSessionIdByConsumedHash(String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select session from RefreshSession session where session.id = :id")
    Optional<RefreshSession> findByIdForUpdate(Long id);

    boolean existsByIdAndUser_IdAndExpiresAtAfter(Long id, Long userId, Instant now);

}
