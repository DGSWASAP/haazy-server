package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.entity.*;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.*;
import com.haazy.org.backend.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class ChatAccess {
    private final ChatRoomRepository rooms;
    private final ChatMessageRepository messages;
    public ChatRoom room(Long id) {return rooms.findById(id).orElseThrow(()->new ChatRoomNotFoundException(id));}
    public ChatRoom locked(Long id) {return rooms.findByIdForUpdate(id).orElseThrow(()->new ChatRoomNotFoundException(id));}
    public ChatMember member(ChatRoom room,Long userId) {
        var member=room.getMembers().get(userId);
        if(member==null)throw new BusinessException(ErrorCode.FORBIDDEN);
        return member;
    }
    public ChatMessage visible(ChatRoom room,Long userId,Long messageId) {
        var member=member(room,userId);
        var message=messages.findByIdAndChatRoomId(messageId,room.getId())
                .orElseThrow(()->new BusinessException(ErrorCode.CHAT_MESSAGE_NOT_FOUND));
        if(message.getId()<=member.getVisibleAfterId() || (member.getHistoryCutoff()!=null
                && message.getRequestId()==null && !message.getCreatedAt().isAfter(member.getHistoryCutoff())))
            throw new BusinessException(ErrorCode.CHAT_MESSAGE_NOT_FOUND);
        return message;
    }
}
