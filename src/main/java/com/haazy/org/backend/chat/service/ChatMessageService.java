package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.*;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.EmailNormalizer;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class ChatMessageService {
    public static final int DEFAULT_LIMIT=500,MAX_LIMIT=1000;
    private final ChatAccess access;
    private final ChatMessageRepository messages;
    private final UserRepository users;
    private final ChatViews views;

    public List<ChatMessageResponseDto> getMessages(Long id,String email) {
        return getMessages(id,email,null,null);
    }
    public List<ChatMessageResponseDto> getMessages(Long id,String email,Integer limit,Long beforeId) {
        Long caller=users.findByEmail(EmailNormalizer.normalize(email)).orElseThrow(()->new BusinessException(ErrorCode.USER_NOT_FOUND)).getId();
        return getMessages(id, caller, limit, beforeId);
    }
    public List<ChatMessageResponseDto> getMessages(Long id,Long caller,Integer limit,Long beforeId) {
        var room=access.room(id);var member=access.member(room,caller);
        int size=limit==null?DEFAULT_LIMIT:Math.min(Math.max(limit,1),MAX_LIMIT);
        var rows=new ArrayList<>(messages.legacyVisible(id,beforeId,member.getVisibleAfterId(),member.getHistoryCutoff(),PageRequest.of(0,size)));
        Collections.reverse(rows);return views.messages(rows);
    }
    public ChatSyncDto.Messages sync(Long id,Long caller,long afterId,int size) {
        if(afterId<0 || size<1 || size>100)throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        var room=access.room(id);var member=access.member(room,caller);
        if(afterId>0 && afterId!=member.getVisibleAfterId())access.visible(room,caller,afterId);
        var rows=messages.visible(id,afterId,member.getVisibleAfterId(),member.getHistoryCutoff(),PageRequest.of(0,size+1));
        boolean more=rows.size()>size;
        if(more)rows=rows.subList(0,size);
        return new ChatSyncDto.Messages(views.messages(rows),rows.isEmpty()?afterId:rows.getLast().getId(),more,messages.lastId(id));
    }
    public void requireMember(Long id,Long caller) {access.member(access.room(id),caller);}
    public List<ChatMessageResponseDto> lookup(Long id,Long caller,List<Long> ids) {
        var room = access.room(id);
        var member = access.member(room, caller);
        if(ids==null || ids.isEmpty() || ids.size()>100 || ids.stream().anyMatch(v->v==null || v<1))
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        var uniqueIds = new LinkedHashSet<>(ids);
        var byId = messages.findByChatRoomIdAndIdIn(room.getId(), uniqueIds).stream()
                .collect(Collectors.toMap(ChatMessage::getId, Function.identity()));
        var ordered = new ArrayList<ChatMessage>(uniqueIds.size());
        for (Long messageId : uniqueIds) {
            ChatMessage message = byId.get(messageId);
            if (message == null || !member.isMessageVisible(message)) {
                throw new BusinessException(ErrorCode.CHAT_MESSAGE_NOT_FOUND);
            }
            ordered.add(message);
        }
        return views.messages(ordered);
    }
}
