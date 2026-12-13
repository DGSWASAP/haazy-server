package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.PasswordResetCode;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordResetCodeRepository extends JpaRepository<PasswordResetCode, Long> {
    // The account lock serializes requests. Lock this row too while renewing it against cleanup.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PasswordResetCode c where c.userId = :userId")
    Optional<PasswordResetCode> findForUpdate(@Param("userId") Long userId);

    @Query("select c.userId from PasswordResetCode c where c.expiresAt <= :cutoff order by c.userId")
    List<Long> expiredUserIds(@Param("cutoff") Instant cutoff, Pageable batch);

    @Modifying
    @Query("delete from PasswordResetCode c where c.userId in :ids and c.expiresAt <= :cutoff")
    int deleteStillExpired(@Param("ids") List<Long> ids, @Param("cutoff") Instant cutoff);
}
