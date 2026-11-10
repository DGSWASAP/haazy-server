package com.haazy.org.backend.chat.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Entity
@Table(name = "chat_rooms")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatRoom {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    // 채팅방 참여자 username 목록 (1:1 채팅은 2명으로 유지)
    // 참여자는 이메일(최대 254자)이다. 방 목록 조회 시 방마다 추가 쿼리가 나가지 않도록 배치로 로딩한다.
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "chat_room_participants", joinColumns = @JoinColumn(name = "chat_room_id"))
    @Column(name = "username", nullable = false, length = 254)
    @BatchSize(size = 50)
    private Set<String> participants = new HashSet<>();

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "creator_email", length = 254)
    private String creatorEmail;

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

    /** 생성자 정보가 없는 레거시 방에서만 생성자를 지정한다. 이미 있으면 바꾸지 않는다. */
    public boolean claimCreatorIfAbsent(String email) {
        if (creatorEmail != null) {
            return false;
        }
        creatorEmail = email;
        return true;
    }

    public void addParticipant(String email, LocalDateTime joinedAt) {
        if (participants.add(email)) {
            historyCutoffs.put(email, joinedAt);
        }
    }
}
