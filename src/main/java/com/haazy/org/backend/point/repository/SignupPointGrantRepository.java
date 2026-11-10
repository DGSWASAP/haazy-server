package com.haazy.org.backend.point.repository;

import com.haazy.org.backend.point.entity.SignupPointGrant;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SignupPointGrantRepository extends JpaRepository<SignupPointGrant, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from SignupPointGrant g where g.emailHash = :emailHash")
    Optional<SignupPointGrant> findForUpdate(@Param("emailHash") String emailHash);
}
