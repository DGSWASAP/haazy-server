package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.*;
import com.haazy.org.backend.chat.entity.*;
import com.haazy.org.backend.chat.repository.*;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class ChatViews {
    private final UserRepository users;
    private final ChatMessageRepository messages;
    private final ChatPhotoRepository photos;
    private final ChatAlbumRepository albums;

    public List<ChatMessageResponseDto> messages(List<ChatMessage> rows) {
        if(rows.isEmpty())return List.of();
        var people=users.findAllById(rows.stream().map(ChatMessage::getSenderId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId,Function.identity()));
        var metadata=photos.metadata(rows.stream().map(ChatMessage::getId).toList()).stream()
                .collect(Collectors.toMap(ChatPhotoRepository.Metadata::getMessageId,Function.identity()));
        var live = metadata.values().stream().filter(p -> p.getDeletedAt() == null)
                .map(ChatPhotoRepository.Metadata::getMessageId).toList();
        Map<Long, List<ChatAlbumRepository.Metadata>> extras = live.isEmpty() ? Map.of()
                : albums.metadata(live).stream().collect(Collectors.groupingBy(ChatAlbumRepository.Metadata::getMessageId));
        return rows.stream().map(m->{
            var p=metadata.get(m.getId());
            ChatSyncDto.Photo photo=p==null?null:new ChatSyncDto.Photo(p.getDeletedAt()==null?photoUrl(m):null,
                    "image/jpeg",p.getByteSize(),p.getWidth(),p.getHeight(),p.getDeletedAt());
            var additional = extras.getOrDefault(m.getId(), List.of()).stream()
                    .map(a -> new ChatSyncDto.Photo(photoUrl(m) + "/" + a.getPosition(), "image/jpeg",
                            a.getByteSize(), a.getWidth(), a.getHeight(), null)).toList();
            return ChatMessageResponseDto.fromEntity(m,people.get(m.getSenderId()),photo,additional);
        }).toList();
    }
    public ChatMessageResponseDto message(ChatMessage row) {return messages(List.of(row)).getFirst();}

    public List<ChatRoomDto.Response> rooms(List<ChatRoom> rows,Long viewer) {
        if(rows.isEmpty())return List.of();
        var people=users.findAllById(rows.stream().flatMap(r->r.getMembers().keySet().stream()).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId,Function.identity()));
        var lastRows=messages.findAllById(rows.stream().map(ChatRoom::getLastMessageId).filter(id->id>0).toList());
        var lastEntities=lastRows.stream().collect(Collectors.toMap(ChatMessage::getId,Function.identity()));
        var last=messages(lastRows).stream().collect(Collectors.toMap(ChatMessageResponseDto::id,Function.identity()));
        var unread=messages.unreadCounts(rows.stream().map(ChatRoom::getId).toList(),viewer).stream()
                .collect(Collectors.toMap(ChatMessageRepository.UnreadCount::getRoomId,ChatMessageRepository.UnreadCount::getTotal));
        return rows.stream().map(r->{
            var membership=r.getMembers().get(viewer);
            var preview=lastEntities.get(r.getLastMessageId());
            boolean visible = preview != null && membership.isMessageVisible(preview);
            var members=r.getMembers().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry->{
                User user=people.get(entry.getKey());
                boolean available = user != null && !user.isWithdrawn();
                return new ChatSyncDto.Member(entry.getKey(),available ? user.getNickname() : User.WITHDRAWN_NICKNAME,
                        available ? user.getAvatarId() : "default",available,entry.getValue().getLastReadMessageId());
            }).toList();
            return new ChatRoomDto.Response(r.getId(),r.getName(),Set.copyOf(r.getParticipants()),r.getCreatedAt(),
                    Set.copyOf(r.getMembers().keySet()),members,r.getKind(),r.getContextId(),r.getLastMessageId(),visible?last.get(r.getLastMessageId()):null,
                    unread.getOrDefault(r.getId(),0L),membership.getLastReadMessageId(), ChatRoomService.canInvite(r, viewer));
        }).toList();
    }
    public ChatRoomDto.Response room(ChatRoom row,Long viewer) {return rooms(List.of(row),viewer).getFirst();}
    private String photoUrl(ChatMessage m) {return "/api/chat/rooms/"+m.getChatRoomId()+"/messages/"+m.getId()+"/photo";}
}
