package com.haazy.org.backend.errand.repository;

import com.haazy.org.backend.errand.entity.ErrandAction;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ActionStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ErrandActionRepository extends JpaRepository<ErrandAction,Long> {
    @Query("select a.errand.id from ErrandAction a where a.id = :actionId")
    Optional<Long> findErrandId(@Param("actionId") Long actionId);

    Optional<ErrandAction> findByIdAndErrand_Id(Long id,Long errandId);
    @EntityGraph(attributePaths="errand") Page<ErrandAction> findByStatus(ActionStatus status,Pageable page);
    @Query("select a.id as id,a.errand.id as errandId from ErrandAction a where a.status=:status and a.deadlineAt<=:now and a.errand.currentActionId=a.id and a.errand.status='IN_PROGRESS' order by a.deadlineAt,a.id")
    List<DueAction> findDue(@Param("status")ActionStatus status,@Param("now")Instant now,Pageable page);
    interface DueAction {Long getId();Long getErrandId();}
}
