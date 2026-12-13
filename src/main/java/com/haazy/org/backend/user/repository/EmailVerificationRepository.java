package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.EmailVerification;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, Long> {
    // Do not infer an expiry for incomplete or inconsistent token metadata.
    String EXPIRED = """
            e.codeExpiresAt <= :cutoff and e.lastSentAt <= :sentBefore
            and ((e.signupTokenHash is null and e.verifiedUntil is null)
                 or (e.signupTokenHash is not null and e.verifiedUntil <= :cutoff))
            """;

    @Query("select e.id from EmailVerification e where " + EXPIRED + " order by e.id")
    List<Long> expiredIds(@Param("cutoff") LocalDateTime cutoff,
                          @Param("sentBefore") LocalDateTime sentBefore, Pageable batch);

    @Modifying
    @Query("delete from EmailVerification e where e.id in :ids and " + EXPIRED)
    int deleteStillExpired(@Param("ids") List<Long> ids, @Param("cutoff") LocalDateTime cutoff,
                           @Param("sentBefore") LocalDateTime sentBefore);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from EmailVerification e where e.email = :email")
    Optional<EmailVerification> findByEmailForUpdate(@Param("email") String email);

    @Modifying
    @Query("delete from EmailVerification e where e.email = :email")
    void deleteForEmail(@Param("email") String email);
}
