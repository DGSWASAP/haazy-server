package com.haazy.org.backend.errand.entity;

import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.Operation;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name="errand_operation_keys",uniqueConstraints=@UniqueConstraint(name="uk_errand_operation_key",
        columnNames={"errand_id","actor_id","operation_type","request_key"}))
@Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class ErrandOperationKey {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="errand_id",nullable=false,updatable=false)
    @OnDelete(action=OnDeleteAction.CASCADE) private Errand errand;
    @Column(name="actor_id",nullable=false,updatable=false) private Long actorId;
    @Enumerated(EnumType.STRING) @Column(name="operation_type",nullable=false,length=16,updatable=false) private Operation operation;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Column(name="result_id",nullable=false,updatable=false) private Long resultId;
    public ErrandOperationKey(Errand errand,Long actorId,Operation operation,String key,Long resultId) {
        this.errand=errand; this.actorId=actorId; this.operation=operation; requestKey=key; this.resultId=resultId;
    }
}
