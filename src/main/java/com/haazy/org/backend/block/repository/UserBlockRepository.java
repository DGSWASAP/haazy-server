package com.haazy.org.backend.block.repository;

import com.haazy.org.backend.block.entity.UserBlock;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

import java.util.Optional;

public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {
    Optional<UserBlock> findByBlocker_IdAndBlocked_Id(Long blocker, Long blocked);

    @EntityGraph(attributePaths = "blocked")
    Page<UserBlock> findByBlocker_Id(Long blocker, Pageable page);

    @Query(
            """
            select count(b) > 0 from UserBlock b
            where (b.blocker.id = :first and b.blocked.id = :second)
               or (b.blocker.id = :second and b.blocked.id = :first)
            """)
    boolean existsBetween(Long first, Long second);

    @Modifying
    @Query("delete from UserBlock b where b.blocker.id = :blocker and b.blocked.id = :blocked")
    int remove(Long blocker, Long blocked);
}
