package com.haazy.org.backend.user.repository;

import com.haazy.org.backend.user.entity.User;
import java.util.Collection;
import java.util.List;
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

    boolean existsByEmail(String email);

    boolean existsByIdAndSecurityVersion(Long id, long securityVersion);

    /** 채팅 소켓 재검증용: [id, securityVersion] 행을 배치로 조회한다. 삭제된 사용자는 결과에 없다. */
    @Query("select u.id, u.securityVersion from User u where u.id in :ids")
    List<Object[]> findSecurityVersions(@Param("ids") Collection<Long> ids);

    /** 채팅방 참여자 검증용: 존재하는 이메일만 반환한다. */
    @Query("select u.email from User u where u.email in :emails")
    List<String> findExistingEmails(@Param("emails") Collection<String> emails);

    Optional<User> findByEmail(String email);
}
