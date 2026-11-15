package com.haazy.org.backend.chat.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatMember {
    @Column(name="joined_at",nullable=false) private LocalDateTime joinedAt;
    @Column(name="visible_after_id",nullable=false) private long visibleAfterId;
    @Column(name="last_read_message_id",nullable=false) private long lastReadMessageId;
    @Column(name="history_cutoff") private LocalDateTime historyCutoff;
    @Column(name="read_at") private LocalDateTime readAt;

    public ChatMember(LocalDateTime joinedAt,long visibleAfterId) {
        this.joinedAt=joinedAt;this.visibleAfterId=visibleAfterId;this.lastReadMessageId=visibleAfterId;
    }

    /** Checks history visibility for a message in this member's room. */
    public boolean isMessageVisible(ChatMessage message) {
        return message.getId() > visibleAfterId
                && (historyCutoff == null
                        || message.getRequestId() != null
                        || message.getCreatedAt().isAfter(historyCutoff));
    }

    public boolean markRead(long messageId,LocalDateTime now) {
        if(messageId<=lastReadMessageId)return false;
        lastReadMessageId=messageId;readAt=now;return true;
    }
}
