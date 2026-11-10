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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id and u.securityVersion = :version")
    Optional<User> findByIdAndSecurityVersionForUpdate(@Param("id") Long id, @Param("version") long version);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.email = :email")
    Optional<User> findByEmailForUpdate(@Param("email") String email);

    boolean existsByGoogleSubject(String googleSubject);

    Optional<User> findByGoogleSubject(String googleSubject);

    boolean existsByEmail(String email);

    boolean existsByIdAndSecurityVersion(Long id, long securityVersion);

    /** 채팅 소켓 재검증용: [id, securityVersion] 행을 배치로 조회한다. 삭제된 사용자는 결과에 없다. */
    @Query("select u.id, u.securityVersion from User u where u.id in :ids")
    List<Object[]> findSecurityVersions(@Param("ids") Collection<Long> ids);

    /**
     * 1:1 방 생성 직렬화용: 대상 사용자 행을 id 순서로 잠그며 조회한다. (서버가 여러 대여도 DB 락으로 직렬화)
     * 항상 같은 순서로 잠그므로 두 요청이 서로 교차해도 데드락이 나지 않는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.email in :emails order by u.id")
    List<User> findAllByEmailInForUpdate(@Param("emails") Collection<String> emails);

    /** 채팅방 참여자 검증용: 존재하는 이메일만 반환한다. */
    @Query("select u.email from User u where u.email in :emails")
    List<String> findExistingEmails(@Param("emails") Collection<String> emails);

    Optional<User> findByEmail(String email);
}
