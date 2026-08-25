package com.haazy.backend.chat.dto;

public class ChatMessageDto{
    public record ChatMessageRequest(String username, String content){
        
    }
}