package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.chat.dto.*;
import com.haazy.org.backend.chat.entity.*;
import com.haazy.org.backend.chat.repository.*;
import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.image.service.ImageProcessor.PreparedImage;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service @RequiredArgsConstructor @Transactional(isolation=Isolation.READ_COMMITTED)
public class ChatService {
    private final ChatAccess access;
    private final ChatMessageRepository messages;
    private final ChatPhotoRepository photos;
    private final ChatAlbumRepository albums;
    private final UserRepository users;
    private final ChatViews views;
    private final ApplicationEventPublisher events;
    private final BlockService blocks;

    public ChatMessageResponseDto sendMessage(Long id,Long caller,ChatMessageRequestDto request) {
        String content=normalizeContent(request==null?null:request.content());
        Long replyTo = replyId(request.replyToMessageId(), content);
        User sender = lockSender(caller);
        var room=access.locked(id);access.member(room,caller);
        String key=(request.requestId()==null?UUID.randomUUID():request.requestId()).toString();
        var previous=messages.findByChatRoomIdAndSenderIdAndRequestId(id,caller,key);
        if(previous.isPresent()) {
            var row = previous.get();
            if (row.getContentDeletedAt() != null || row.getKind() != ChatMessage.Kind.TEXT
                    || !row.getContent().equals(content) || !Objects.equals(row.getReplyToMessageId(), replyTo))
                throw conflict();
            return views.message(previous.get());
        }
        return save(room,sender,key,content,ChatMessage.Kind.TEXT,List.of(),replyTo);
    }
    public ChatMessageResponseDto sendPhoto(Long id,Long caller,UUID requestId,PreparedImage image) {
        return sendAlbum(id, caller, requestId, List.of(image), "", null);
    }

    public ChatMessageResponseDto sendAlbum(Long id, Long caller, UUID requestId,
                                             List<PreparedImage> images, String content, String replyToMessageId) {
        Long replyTo = replyId(replyToMessageId, content);
        if (requestId == null || images.isEmpty() || images.size() > ChatPhotoService.ALBUM_LIMIT)
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        User sender = lockSender(caller);
        var room = access.locked(id);
        access.member(room, caller);
        var previous = messages.findByChatRoomIdAndSenderIdAndRequestId(id, caller, requestId.toString());
        if (previous.isPresent()) {
            var row = previous.get();
            if (row.getKind() != ChatMessage.Kind.PHOTO || row.getContentDeletedAt() != null
                    || !row.getContent().equals(content) || !Objects.equals(row.getReplyToMessageId(), replyTo)) throw conflict();
            var cover = photos.findById(row.getId()).orElseThrow(this::conflict);
            if (cover.getDeletedAt() != null || !cover.getImageHash().equals(hash(images.getFirst().bytes()))
                    || !albums.hashes(row.getId()).equals(images.stream().skip(1).map(i -> hash(i.bytes())).toList()))
                throw conflict();
            return views.message(row);
        }
        return save(room, sender, requestId.toString(), content, ChatMessage.Kind.PHOTO, images, replyTo);
    }
    private static Long replyId(String value, String content) {
        if (value == null) return null;
        if (content.isBlank() || !value.matches("[1-9][0-9]{0,18}"))
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
    }

    // Called under the same room lock as deletion. Never fetch photo bytes for a reply.
    private void requireReplyTarget(ChatRoom room, Long caller, Long id) {
        var target = access.visible(room, caller, id);
        if (target.getContentDeletedAt() != null ||
                (target.getKind() == ChatMessage.Kind.PHOTO && photos.metadata(List.of(id)).stream()
                        .noneMatch(photo -> photo.getDeletedAt() == null)))
            throw new BusinessException(ErrorCode.CHAT_MESSAGE_NOT_FOUND);
    }

    private User lockSender(Long userId) {
        return users.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private ChatMessageResponseDto save(ChatRoom room,User sender,String requestId,String content,
                                        ChatMessage.Kind kind, List<PreparedImage> images, Long replyTo) {
        Long caller = sender.getId();
        if (room.getMembers().size() == 2) {
            Long peer = room.getMembers().keySet().stream().filter(id -> !id.equals(caller))
                    .findFirst().orElseThrow();
            blocks.requireAllowed(caller, peer);
        }
        if (replyTo != null) requireReplyTarget(room, caller, replyTo);
        var saved = messages.saveAndFlush(ChatMessage.sent(room.getId(), caller, requestId, content, kind, now(), replyTo));
        if (!images.isEmpty()) {
            var cover = images.getFirst();
            photos.saveAndFlush(new ChatMessagePhoto(saved, hash(cover.bytes()), cover.bytes(), cover.width(), cover.height()));
            for (int i = 1; i < images.size(); i++) {
                var image = images.get(i);
                albums.save(new ChatAlbumPhoto(saved, i + 1, hash(image.bytes()), image));
            }
        }
        room.recordMessage(saved.getId());
        var response=views.message(saved);events.publishEvent(new ChatRealtime.MessageCommitted(response));return response;
    }
    public ChatSyncDto.ReadReceipt markRead(Long id,Long caller,Long messageId) {
        if(messageId==null || messageId<1)throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        var room=access.locked(id);var member=access.member(room,caller);access.visible(room,caller,messageId);
        boolean changed=member.markRead(messageId,now());
        var receipt=new ChatSyncDto.ReadReceipt(id,caller,member.getLastReadMessageId(),member.getReadAt());
        if(changed)events.publishEvent(new ChatRealtime.ReadCommitted(receipt));return receipt;
    }
    @Transactional(readOnly=true)
    public byte[] downloadPhoto(Long id,Long messageId,Long caller) {
        var room=access.room(id);access.visible(room,caller,messageId);
        var photo=photos.findById(messageId).orElseThrow(()->new BusinessException(ErrorCode.CHAT_PHOTO_NOT_FOUND));
        if(photo.getDeletedAt()!=null)throw new BusinessException(ErrorCode.CHAT_PHOTO_NOT_FOUND);
        return photo.getImageBytes();
    }
    @Transactional(readOnly = true)
    public byte[] downloadAlbumPhoto(Long id, Long messageId, Long caller, int position) {
        access.visible(access.room(id), caller, messageId);
        return albums.availableBytes(id, messageId, position)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHAT_PHOTO_NOT_FOUND));
    }

    public ChatMessageResponseDto deleteText(Long id, Long messageId, Long caller) {
        var message = access.visible(access.locked(id), caller, messageId);
        if (!Objects.equals(message.getSenderId(), caller)) throw new BusinessException(ErrorCode.FORBIDDEN);
        // Check access even for a retry, but a lost confirmation must survive the deadline.
        if (message.getContentDeletedAt() != null) return views.message(message);
        if (message.getContent().isBlank()) throw new BusinessException(ErrorCode.CHAT_MESSAGE_CONTENT_REQUIRED);
        message.removeContent(deletionTime(message, ErrorCode.CHAT_TEXT_DELETE_EXPIRED));
        var response = views.message(message);
        events.publishEvent(new ChatRealtime.MessageCommitted(response));
        return response;
    }

    public ChatMessageResponseDto deletePhoto(Long id,Long messageId,Long caller) {
        var room=access.locked(id);var message=access.visible(room,caller,messageId);
        if(!Objects.equals(message.getSenderId(),caller))throw new BusinessException(ErrorCode.FORBIDDEN);
        var photo=photos.findById(messageId).orElseThrow(()->new BusinessException(ErrorCode.CHAT_PHOTO_NOT_FOUND));
        if(photo.getDeletedAt()==null) {
            var time = deletionTime(message, ErrorCode.CHAT_PHOTO_DELETE_EXPIRED);
            albums.removeImages(messageId);
            photo.remove(time);
            message.photoRemoved();
            photos.flush();
            var response=views.message(message);events.publishEvent(new ChatRealtime.MessageCommitted(response));return response;
        }
        return views.message(message);
    }
    // Check the original send time after acquiring the room lock. An already
    // applied deletion is an acknowledgement retry, never a new mutation.
    private LocalDateTime deletionTime(ChatMessage message, ErrorCode expired) {
        var time = LocalDateTime.now();
        if (!message.canDeleteAt(time)) throw new BusinessException(expired);
        return time.truncatedTo(ChronoUnit.MICROS);
    }

    private LocalDateTime now() {return LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);}
    static String normalizeContent(String raw) {
        if(raw==null)throw new BusinessException(ErrorCode.CHAT_MESSAGE_CONTENT_REQUIRED);
        String content=raw.replaceAll("[\\p{Cc}&&[^\\n\\t]]","").strip();
        if(content.isEmpty())throw new BusinessException(ErrorCode.CHAT_MESSAGE_CONTENT_REQUIRED);
        if(content.length()>ChatMessage.MAX_CONTENT_LENGTH)throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        return content;
    }
    private BusinessException conflict() {return new BusinessException(ErrorCode.CHAT_REQUEST_CONFLICT);}
    private String hash(byte[] bytes) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
}
