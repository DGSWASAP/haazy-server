package com.haazy.org.backend.point.repository;

import com.haazy.org.backend.user.entity.User;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PointSummaryRepository extends Repository<User, Long> {
    // One statement gives ledger, holds and counts the same database snapshot.
    @Query(value = """
            select
              (select coalesce(sum(t.amount),0) from point_transactions t where t.user_id=u.id) as confirmedBalance,
              (select coalesce(sum(h.amount),0) from errand_point_holds h where h.requester_id=u.id and h.state='RESERVED') as reservedPoints,
              (select coalesce(sum(h.amount),0) from errand_point_holds h where h.performer_id=u.id and h.state='RESERVED') as pendingRewardPoints,
              (select count(*) from errands e where e.performer_id=u.id and e.status='COMPLETED') as completedErrandCount,
              (select count(*) from community_posts p where p.user_id=u.id and p.hidden=false) as communityPostCount,
              (select count(*) from errands e where e.requester_id=u.id and e.price>0
                 and e.status not in ('COMPLETED','CANCELLED','CLOSED')
                 and not exists (select 1 from errand_point_holds h where h.errand_id=e.id)) as unfundedRequestedErrandCount,
              (select count(*) from errands e where e.performer_id=u.id and e.price>0
                 and e.status not in ('COMPLETED','CANCELLED','CLOSED')
                 and not exists (select 1 from errand_point_holds h where h.errand_id=e.id)) as unfundedAssignedErrandCount
            from users u where u.id=:userId
            """, nativeQuery = true)
    Optional<Snapshot> snapshot(@Param("userId") Long userId);

    interface Snapshot {
        long getConfirmedBalance();
        long getReservedPoints();
        long getPendingRewardPoints();
        long getCompletedErrandCount();
        long getCommunityPostCount();
        long getUnfundedRequestedErrandCount();
        long getUnfundedAssignedErrandCount();
    }
}
