package com.haazy.org.backend.settings.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.*;

@Entity
@Table(
    name = "support_inquiries",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_inquiry_owner_request",
            columnNames = {"user_id", "request_id"}),
    indexes = {
      @Index(name = "idx_inquiry_owner_created", columnList = "user_id,created_at,id"),
      @Index(name = "idx_inquiry_created", columnList = "created_at,id")
    })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SupportInquiry {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "user_id", nullable = false, updatable = false)
  private Long userId;

  @Column(name = "request_id", nullable = false, updatable = false, length = 36)
  private String requestId;

  @Column(nullable = false, updatable = false, length = 100)
  private String title;

  @Column(nullable = false, updatable = false, length = 5000)
  private String content;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private Status status;

  @Column(length = 5000)
  private String answer;

  @Column(name = "processed_by")
  private Long processedBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  public enum Status {
    OPEN,
    ANSWERED,
    CLOSED
  }

  public SupportInquiry(Long userId, UUID requestId, String title, String content) {
    this.userId = userId;
    this.requestId = requestId.toString();
    this.title = title;
    this.content = content;
    status = Status.OPEN;
    createdAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    updatedAt = createdAt;
  }

  public void process(Status status, String answer, Long adminId) {
    this.status = status;
    this.answer = answer;
    processedBy = adminId;
    updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
  }
}
