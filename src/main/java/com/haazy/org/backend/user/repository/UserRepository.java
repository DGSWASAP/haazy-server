package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.User;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    boolean existsByGoogleSubject(String googleSubject);

    Optional<User> findByGoogleSubject(String googleSubject);

    Optional<User> findByNaverSubject(String naverSubject);

    boolean existsByEmail(String email);

    boolean existsByIdAndSecurityVersion(Long id, long securityVersion);

    Optional<User> findByEmail(String email);
}
