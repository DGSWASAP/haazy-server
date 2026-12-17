package com.haazy.org.backend.errand.repository;

import com.haazy.org.backend.errand.entity.ErrandApplication;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ApplicationStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ErrandApplicationRepository extends JpaRepository<ErrandApplication,Long> {
    @Query("""
            select a.id as id, a.errand.id as errandId from ErrandApplication a
            where a.applicantId = :userId and a.status = :status and a.errand.status = 'MATCHING' order by a.id
            """)
    List<Pending> findPendingForMatchingErrand(@Param("userId") Long userId, @Param("status") ApplicationStatus status);

    interface Pending {
        Long getId();
        Long getErrandId();
    }

    Optional<ErrandApplication> findByIdAndErrand_Id(Long id,Long errandId);
    Optional<ErrandApplication> findByErrand_IdAndApplicantIdAndStatus(Long errandId,Long applicantId,ApplicationStatus status);
    java.util.List<ErrandApplication> findByErrand_IdAndStatusOrderByIdAsc(Long errandId,ApplicationStatus status);
    String APPLICATION_LIST = """
            select a.id as id, e.id as errandId, e.title as errandTitle, a.applicantId as applicantId,
                   a.status as status, a.message as message, a.createdAt as createdAt, a.updatedAt as updatedAt
            from ErrandApplication a join a.errand e
            """;

    @Query(value = APPLICATION_LIST + " where a.errand.id = :errandId",
            countQuery = "select count(a) from ErrandApplication a where a.errand.id = :errandId")
    Page<ApplicationListRow> findListedByErrandId(@Param("errandId") Long errandId, Pageable page);

    @Query(value = APPLICATION_LIST + " where a.applicantId = :applicantId",
            countQuery = "select count(a) from ErrandApplication a where a.applicantId = :applicantId")
    Page<ApplicationListRow> findListedByApplicantId(@Param("applicantId") Long applicantId, Pageable page);

    interface ApplicationListRow {
        Long getId();
        Long getErrandId();
        String getErrandTitle();
        Long getApplicantId();
        ApplicationStatus getStatus();
        String getMessage();
        Instant getCreatedAt();
        Instant getUpdatedAt();
    }

    @Query("""
            select u.id as id, u.nickname as nickname, u.avatarId as avatarId, u.withdrawnAt as withdrawnAt
            from User u where u.id in :ids
            """)
    List<ApplicantDisplay> findApplicantDisplays(@Param("ids") Collection<Long> ids);

    interface ApplicantDisplay {
        Long getId();
        String getNickname();
        String getAvatarId();
        Instant getWithdrawnAt();
    }

    @Query("select distinct a.applicantId from ErrandApplication a where a.errand.id=:id and a.status=:status")
    java.util.List<Long> findApplicantIds(@Param("id")Long id,@Param("status")ApplicationStatus status);
    @Modifying(flushAutomatically=true)
    @Query("update ErrandApplication a set a.status=:rejected,a.activeKey=null,a.updatedAt=:now where a.errand.id=:errandId and a.status=:applied")
    int rejectPending(@Param("errandId")Long errandId,@Param("applied")ApplicationStatus applied,
                      @Param("rejected")ApplicationStatus rejected,@Param("now")Instant now);
}
