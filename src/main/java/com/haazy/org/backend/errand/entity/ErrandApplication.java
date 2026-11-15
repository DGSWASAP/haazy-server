package com.haazy.org.backend.errand.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ApplicationStatus;

@Entity
@Table(name = "errand_applications", indexes = @Index(name="idx_errand_application_user",columnList="applicant_id,created_at,id"))
@Getter @NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ErrandApplication {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name="errand_id",nullable=false,updatable=false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Errand errand;
    @Column(name="applicant_id",nullable=false,updatable=false) private Long applicantId;
    @Column(name="active_key",unique=true,length=80) private String activeKey;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private ApplicationStatus status;
    @Column(nullable=false,length=500,updatable=false) private String message;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;

    public ErrandApplication(Errand errand,Long applicantId,String message,Instant now) {
        this.errand=errand; this.applicantId=applicantId; this.message=message;
        activeKey=errand.getId()+":"+applicantId; status=ApplicationStatus.APPLIED;
        createdAt=now; updatedAt=now;
    }
    public void withdraw(Instant now) {status=ApplicationStatus.WITHDRAWN; activeKey=null; updatedAt=now;}
    public void select(Instant now) {status=ApplicationStatus.SELECTED; updatedAt=now;}
}
