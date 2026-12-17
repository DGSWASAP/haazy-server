package com.haazy.org.backend.chat.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "chat_messages",uniqueConstraints=@UniqueConstraint(name="uk_chat_message_request",columnNames={"chat_room_id","sender_id","client_request_id"}),
        indexes=@Index(name="idx_chat_message_room_id",columnList="chat_room_id,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatMessage {
    public static final int MAX_CONTENT_LENGTH=1000;
    public enum Kind { TEXT, PHOTO }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "chat_room_id", nullable = false)
    private Long chatRoomId;

    @Column(nullable = false,length=MAX_CONTENT_LENGTH)
    private String content;

    @Column(nullable = false, length = 254)
    private String sender;

    @Column(name="sender_id",updatable=false) private Long senderId;
    @Column(name="client_request_id",length=36,updatable=false) private String requestId;
    @Column(name="reply_to_message_id",updatable=false)
    private Long replyToMessageId;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.ColumnDefault("'TEXT'")
    @Column(nullable=false,length=16,updatable=false) private Kind kind=Kind.TEXT;
    @org.hibernate.annotations.ColumnDefault("0")
    @Column(nullable=false) private long revision;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chat_room_id", insertable = false, updatable = false)
    private ChatRoom chatRoom;

    @Builder
    public ChatMessage(Long chatRoomId, String content, String sender, LocalDateTime createdAt) {
        this.chatRoomId = chatRoomId;
        this.content = content;
        this.sender = sender;
        this.createdAt = createdAt;
    }

    public static ChatMessage sent(Long roomId,Long senderId,String requestId,String content,Kind kind,LocalDateTime now) {
        return sent(roomId, senderId, requestId, content, kind, now, null);
    }

    public static ChatMessage sent(Long roomId, Long senderId, String requestId, String content, Kind kind,
                                   LocalDateTime now, Long replyToMessageId) {
        // The legacy column stays non-null. New messages identify senders by ID alone.
        var message=new ChatMessage(roomId,content,"",now);
        message.replyToMessageId = replyToMessageId;
        message.senderId=senderId;message.requestId=requestId;message.kind=kind;return message;
    }
    @Column(name = "content_deleted_at")
    private LocalDateTime contentDeletedAt;

    public LocalDateTime deletionDeadline() { return createdAt.plusMinutes(20); }

    public boolean canDeleteAt(LocalDateTime time) {
        return createdAt != null && !time.isBefore(createdAt) && !time.isAfter(deletionDeadline());
    }

    public void removeContent(LocalDateTime now) {
        content = "삭제된 메시지";
        contentDeletedAt = now;
        revision++;
    }

    public void photoRemoved() {revision++;}
}
