package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.PasswordResetCode;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PasswordResetCodeRepository extends JpaRepository<PasswordResetCode, Long> {
}
