package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.image.service.ImageProcessor;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service @RequiredArgsConstructor
public class ChatPhotoService {
    private final ChatMessageService history;
    private final ImageProcessor images;
    private final ChatService chat;
    public ChatMessageResponseDto upload(Long id,Long caller,UUID requestId,MultipartFile image) {
        if(requestId==null)throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        history.requireMember(id,caller);
        var prepared=images.prepare(image,2048);
        return chat.sendPhoto(id,caller,requestId,prepared);
    }
}
