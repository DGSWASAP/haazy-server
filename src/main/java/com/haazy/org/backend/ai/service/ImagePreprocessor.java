package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class ImagePreprocessor {
    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final long MAX_PIXELS = 20_000_000L;
    private static final int MAX_EDGE = 1024;

    public PreparedImage prepare(MultipartFile file) {
        if (file == null || file.isEmpty()) throw invalidImage();
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException(ErrorCode.AI_IMAGE_TOO_LARGE);
        }
        // Read a bounded amount even if a MultipartFile reports an incorrect size.
        try (var source = file.getInputStream()) {
            byte[] bytes = source.readNBytes((int) MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new BusinessException(ErrorCode.AI_IMAGE_TOO_LARGE);
            }
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) throw invalidImage();
                ImageReader reader = readers.next();
                try {
                    String format = reader.getFormatName();
                    if (!format.equalsIgnoreCase("JPEG") && !format.equalsIgnoreCase("PNG")) {
                        throw invalidImage();
                    }
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
                        throw invalidImage();
                    }
                    ImageReadParam params = reader.getDefaultReadParam();
                    int sample = Math.max(1, Math.max(width, height) / MAX_EDGE);
                    params.setSourceSubsampling(sample, sample, 0, 0);
                    BufferedImage decoded = reader.read(0, params);
                    if (decoded == null) throw invalidImage();
                    double ratio = Math.min(1.0, (double) MAX_EDGE / Math.max(decoded.getWidth(), decoded.getHeight()));
                    var resized = new BufferedImage(Math.max(1, (int) Math.round(decoded.getWidth() * ratio)),
                            Math.max(1, (int) Math.round(decoded.getHeight() * ratio)), BufferedImage.TYPE_INT_RGB);
                    var graphics = resized.createGraphics();
                    try {
                        graphics.setColor(Color.WHITE);
                        graphics.fillRect(0, 0, resized.getWidth(), resized.getHeight());
                        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                        graphics.drawImage(decoded, 0, 0, resized.getWidth(), resized.getHeight(), null);
                    } finally {
                        graphics.dispose();
                        decoded.flush();
                    }
                    // Re-encoding drops EXIF/GPS metadata and never forwards the original file.
                    try (var output = new ByteArrayOutputStream()) {
                        if (!ImageIO.write(resized, "JPEG", output)) throw invalidImage();
                        return new PreparedImage("image/jpeg", Base64.getEncoder().encodeToString(output.toByteArray()));
                    } finally {
                        resized.flush();
                    }
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw invalidImage();
        }
    }

    private BusinessException invalidImage() {
        return new BusinessException(ErrorCode.AI_INVALID_IMAGE);
    }

    public record PreparedImage(String mimeType, String base64) {}
}
