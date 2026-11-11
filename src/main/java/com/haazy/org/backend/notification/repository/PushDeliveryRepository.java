package com.haazy.org.backend.notification.repository;

import com.haazy.org.backend.notification.entity.PushDelivery;
import com.haazy.org.backend.notification.entity.PushTypes.DeliveryState;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.*;

public interface PushDeliveryRepository extends JpaRepository<PushDelivery, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from PushDelivery d where d.id=:id")
    Optional<PushDelivery> lock(@Param("id") Long id);

    @Query(
            "select d.id from PushDelivery d where (d.state in :ready and d.nextAttemptAt<=:now) or"
                + " (d.state=:sending and d.leaseUntil<=:now) order by d.id")
    List<Long> due(
            @Param("ready") Collection<DeliveryState> ready,
            @Param("sending") DeliveryState sending,
            @Param("now") Instant now,
            Pageable page);
}
