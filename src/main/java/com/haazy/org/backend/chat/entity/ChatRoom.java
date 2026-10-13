package com.haazy.org.backend.chat.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.HashSet;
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

    // 채팅방 참여자 username 목록 (1:1 채팅은 2명으로 생성되며, addParticipant()로 추가 가능)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "chat_room_participants", joinColumns = @JoinColumn(name = "chat_room_id"))
    @Column(name = "username", nullable = false, length = 50)
    private Set<String> participants = new HashSet<>();

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Builder
    public ChatRoom(String name, Set<String> participants, LocalDateTime createdAt) {
        this.name = name;
        this.participants = participants != null ? participants : new HashSet<>();
        this.createdAt = createdAt;
    }

    public void addParticipant(String username) {
        this.participants.add(username);
    }
}
