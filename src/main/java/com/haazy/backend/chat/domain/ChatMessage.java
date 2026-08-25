package com.haazy.backend.chat.domain;


import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;

@Entity
@Table(name = "chat_messages")
@Getter

public class ChatMessage {

}
