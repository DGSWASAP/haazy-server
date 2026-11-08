package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
@RequiredArgsConstructor
public class ImagePreprocessor {
    public static final long MAX_BYTES = ImageProcessor.MAX_BYTES;
    private final ImageProcessor images;

    public PreparedImage prepare(MultipartFile file) {
        try {
            var image = images.prepare(file, 1024);
            return new PreparedImage("image/jpeg", Base64.getEncoder().encodeToString(image.bytes()));
        } catch (BusinessException exception) {
            ErrorCode code = exception.getErrorCode() == ErrorCode.IMAGE_TOO_LARGE
                    ? ErrorCode.AI_IMAGE_TOO_LARGE : ErrorCode.AI_INVALID_IMAGE;
            throw new BusinessException(code);
        }
    }

    public record PreparedImage(String mimeType, String base64) {}
}
