package com.haazy.org.backend.errand.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name="errand_review_opinions",uniqueConstraints=@UniqueConstraint(name="uk_errand_opinion_request",
        columnNames={"action_id","author_id","request_key"}))
@Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class ErrandReviewOpinion {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="action_id",nullable=false,updatable=false)
    @OnDelete(action=OnDeleteAction.CASCADE) private ErrandAction action;
    @Column(name="author_id",nullable=false,updatable=false) private Long authorId;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Column(nullable=false,length=2000,updatable=false) private String content;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    public ErrandReviewOpinion(ErrandAction action,Long authorId,String key,String content,Instant now) {
        this.action=action;this.authorId=authorId;requestKey=key;this.content=content;createdAt=now;
    }
}
