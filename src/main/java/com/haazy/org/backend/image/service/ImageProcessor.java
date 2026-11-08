package com.haazy.org.backend.image.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class ImageProcessor {
    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final long MAX_PIXELS = 20_000_000L;

    public PreparedImage prepare(MultipartFile file, int maxEdge) {
        if (maxEdge < 1) throw new IllegalArgumentException("maxEdge must be positive");
        if (file == null || file.isEmpty()) throw invalidImage();
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
        }
        // Read a bounded amount even if a MultipartFile reports an incorrect size.
        try (var source = file.getInputStream()) {
            byte[] bytes = source.readNBytes((int) MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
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
                    int sample = Math.max(1, Math.max(width, height) / maxEdge);
                    params.setSourceSubsampling(sample, sample, 0, 0);
                    BufferedImage decoded = reader.read(0, params);
                    if (decoded == null) throw invalidImage();
                    int orientation = ImageOrientation.read(bytes);
                    int orientedWidth = orientation >= 5 ? decoded.getHeight() : decoded.getWidth();
                    int orientedHeight = orientation >= 5 ? decoded.getWidth() : decoded.getHeight();
                    double ratio = Math.min(1.0, (double) maxEdge / Math.max(orientedWidth, orientedHeight));
                    var resized = new BufferedImage(Math.max(1, (int) Math.round(orientedWidth * ratio)),
                            Math.max(1, (int) Math.round(orientedHeight * ratio)), BufferedImage.TYPE_INT_RGB);
                    var graphics = resized.createGraphics();
                    try {
                        graphics.setColor(Color.WHITE);
                        graphics.fillRect(0, 0, resized.getWidth(), resized.getHeight());
                        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                        graphics.scale((double) resized.getWidth() / orientedWidth,
                                (double) resized.getHeight() / orientedHeight);
                        graphics.drawImage(decoded, ImageOrientation.transform(orientation,
                                decoded.getWidth(), decoded.getHeight()), null);
                    } finally {
                        graphics.dispose();
                        decoded.flush();
                    }
                    // Re-encoding drops EXIF/GPS metadata and never forwards the original file.
                    try (var output = new ByteArrayOutputStream()) {
                        if (!ImageIO.write(resized, "JPEG", output)) throw invalidImage();
                        if (output.size() > MAX_BYTES) throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
                        return new PreparedImage(output.toByteArray(), resized.getWidth(), resized.getHeight());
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
        return new BusinessException(ErrorCode.INVALID_IMAGE);
    }

    public record PreparedImage(byte[] bytes, int width, int height) {}
}
