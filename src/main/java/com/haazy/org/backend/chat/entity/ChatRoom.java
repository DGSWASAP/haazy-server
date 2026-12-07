package com.haazy.org.backend.chat.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "chat_rooms")
@org.hibernate.annotations.DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatRoom {
    public enum Kind { DIRECT, GROUP, ERRAND, LOST_ITEM }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    // 채팅방 참여자 username 목록 (1:1 채팅은 2명으로 유지)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "chat_room_participants", joinColumns = @JoinColumn(name = "chat_room_id"))
    @org.hibernate.annotations.BatchSize(size=50)
    @Column(name = "username", nullable = false, length = 254)
    private Set<String> participants = new HashSet<>();

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "creator_email", length = 254)
    private String creatorEmail;

    @Column(name="creator_user_id") private Long creatorUserId;
    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.ColumnDefault("'GROUP'")
    @Column(nullable=false,length=20) private Kind kind=Kind.GROUP;
    @Column(name="context_id",updatable=false) private Long contextId;
    @Column(name="direct_key",unique=true,length=100) private String directKey;
    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name="last_message_id",nullable=false) private long lastMessageId;
    @org.hibernate.annotations.ColumnDefault("true")
    @Column(name="identity_migrated",nullable=false) private boolean identityMigrated=true;

    @ElementCollection
    @CollectionTable(name="chat_room_members",joinColumns=@JoinColumn(name="chat_room_id"))
    @MapKeyColumn(name="user_id",nullable=false)
    private Map<Long,ChatMember> members=new HashMap<>();

    @ElementCollection
    @CollectionTable(name = "chat_room_join_cutoffs", joinColumns = @JoinColumn(name = "chat_room_id"))
    @MapKeyColumn(name = "participant_email", length = 254)
    @Column(name = "joined_at", nullable = false)
    private Map<String, LocalDateTime> historyCutoffs = new HashMap<>();

    @Builder
    public ChatRoom(String name, Set<String> participants, LocalDateTime createdAt, String creatorEmail) {
        this.name = name;
        this.participants = participants != null ? participants : new HashSet<>();
        this.createdAt = createdAt;
        this.creatorEmail = creatorEmail;
    }

    public void addParticipant(String email, LocalDateTime joinedAt) {
        if (participants.add(email)) {
            historyCutoffs.put(email, joinedAt);
        }
    }

    public void initialize(Long creatorId,Kind kind,Long contextId,String directKey,Set<Long> userIds) {
        this.creatorUserId=creatorId;this.kind=kind;this.contextId=contextId;this.directKey=directKey;
        userIds.forEach(id->members.put(id,new ChatMember(createdAt,0)));
    }
    public void adoptDirectKey(String key) {this.directKey=key;this.kind=Kind.DIRECT;}
    public void addMember(Long id,String email,LocalDateTime now,long visibleAfterId) {
        if(members.containsKey(id))return;
        members.put(id,new ChatMember(now,visibleAfterId));addParticipant(email,now);
    }
    public void removeMember(Long id, String email) {
        if (members.remove(id) == null) return;
        participants.removeIf(participant -> matchesEmail(participant, email));
        historyCutoffs.keySet().removeIf(key -> matchesEmail(key, email));
    }
    public void transferCreator(Long userId, String email) {
        creatorUserId = userId;
        creatorEmail = email;
    }
    public void recordMessage(long messageId) {lastMessageId=Math.max(lastMessageId,messageId);}
    public boolean claimCreatorIfAbsent(Long userId,String email) {
        if(creatorUserId!=null || creatorEmail!=null)return false;
        creatorUserId=userId;creatorEmail=email;return true;
    }

    public void anonymizeAccount(Long userId, String email, String replacement) {
        if (Objects.equals(userId, creatorUserId) || matchesEmail(creatorEmail, email)) {
            creatorEmail = replacement;
        }
        if (participants.removeIf(participant -> matchesEmail(participant, email))) {
            participants.add(replacement);
        }
        // Old spellings of the same address can appear more than once. Keep the latest cutoff.
        var cutoff = historyCutoffs.entrySet().stream()
                .filter(entry -> matchesEmail(entry.getKey(), email))
                .map(Map.Entry::getValue)
                .max(LocalDateTime::compareTo);
        cutoff.ifPresent(value -> {
            historyCutoffs.keySet().removeIf(key -> matchesEmail(key, email));
            historyCutoffs.put(replacement, value);
        });
    }

    private boolean matchesEmail(String candidate, String email) {
        return candidate != null && candidate.trim().equalsIgnoreCase(email);
    }
}
