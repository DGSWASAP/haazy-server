package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.image.service.ImageProcessor;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service @RequiredArgsConstructor
public class ChatPhotoService {
    public static final int ALBUM_LIMIT = 5;
    private final ChatMessageService history;
    private final ImageProcessor images;
    private final ChatService chat;
    public ChatMessageResponseDto album(Long id, Long caller, UUID requestId, List<MultipartFile> files, String caption) {
        return album(id, caller, requestId, files, caption, null);
    }

    public ChatMessageResponseDto album(Long id, Long caller, UUID requestId, List<MultipartFile> files,
                                        String caption, String replyToMessageId) {
        history.requireMember(id, caller);
        if (requestId == null || files == null || files.isEmpty() || files.size() > ALBUM_LIMIT)
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        if (files.stream().mapToLong(MultipartFile::getSize).sum() > ImageProcessor.MAX_BYTES)
            throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
        String content = caption == null || caption.isBlank() ? "" : ChatService.normalizeContent(caption);
        // Decode sequentially, outside the room lock. No storage before all images validate.
        var prepared = files.stream().map(file -> images.prepare(file, 2048)).toList();
        return chat.sendAlbum(id, caller, requestId, prepared, content, replyToMessageId);
    }

    public ChatMessageResponseDto upload(Long id,Long caller,UUID requestId,MultipartFile image) {
        if(requestId==null)throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        history.requireMember(id,caller);
        var prepared=images.prepare(image,2048);
        return chat.sendPhoto(id,caller,requestId,prepared);
    }
}
