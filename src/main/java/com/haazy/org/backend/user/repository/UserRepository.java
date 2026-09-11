package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    boolean existsByGoogleSubject(String googleSubject);

    Optional<User> findByGoogleSubject(String googleSubject);

    Optional<User> findByNaverSubject(String naverSubject);

    boolean existsByUserId(String userId);

    Optional<User> findByUserId(String userId);
}
