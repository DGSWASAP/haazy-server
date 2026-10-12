package com.haazy.org.backend.chat.exception;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;

public class ChatRoomNotFoundException extends BusinessException {

    public ChatRoomNotFoundException(Long chatRoomId) {
        super(ErrorCode.CHAT_ROOM_NOT_FOUND);
    }
}
