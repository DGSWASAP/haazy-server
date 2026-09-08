package com.haazy.org.backend.chat.entity;



import jakarta.persistence.*;

import lombok.AccessLevel;

import lombok.Builder;

import lombok.Getter;

import lombok.NoArgsConstructor;



import java.time.LocalDateTime;



@Entity

@Table(name = "chat_messages")

@Getter

@NoArgsConstructor(access = AccessLevel.PROTECTED)

public class ChatMessage {



    @Id

    @GeneratedValue(strategy = GenerationType.IDENTITY)

    private Long id;


    @Column(name = "chat_room_id", nullable = false)

    private Long chatRoomId;



    @Column(nullable = false, length = 1000)

    private String content;



    @Column(nullable = false, length = 50)

    private String sender;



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



    public void setChatRoom(ChatRoom chatRoom) {

        this.chatRoom = chatRoom;

        this.chatRoomId = chatRoom.getId();

    }

}

