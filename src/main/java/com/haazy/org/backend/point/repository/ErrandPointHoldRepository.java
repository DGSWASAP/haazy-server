package com.haazy.org.backend.point.repository;

import com.haazy.org.backend.point.entity.ErrandPointHold;
import com.haazy.org.backend.point.entity.PointHoldState;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ErrandPointHoldRepository extends JpaRepository<ErrandPointHold, Long> {
    Optional<ErrandPointHold> findByErrandId(Long errandId);

    @Query("select coalesce(sum(h.amount),0) from ErrandPointHold h where h.requesterId=:userId and h.state=:state")
    long reservedByUser(@Param("userId") Long userId, @Param("state") PointHoldState state);

    @Query("select count(h) from ErrandPointHold h where h.state=:state and (h.requesterId=:userId or h.performerId=:userId)")
    long activeForUser(@Param("userId") Long userId, @Param("state") PointHoldState state);
}
