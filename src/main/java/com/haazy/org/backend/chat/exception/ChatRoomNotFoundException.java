package com.haazy.org.backend.chat.exception;

public class ChatRoomNotFoundException extends ChatException {
    public ChatRoomNotFoundException(Long chatRoomId) {
        super("Chat room not found: " + chatRoomId);
    }
}
