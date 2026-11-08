package com.haazy.org.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

class ImagePreprocessorTest {
    private final ImagePreprocessor preprocessor = new ImagePreprocessor(new ImageProcessor());

    @Test
    void resizesPngToJpegAndFlattensTransparency() throws Exception {
        byte[] original = image("PNG", 2400, 1200, true);
        var prepared = preprocessor.prepare(new MockMultipartFile("image", "photo.png", "image/png", original));
        byte[] bytes = Base64.getDecoder().decode(prepared.base64());
        assertThat(prepared.mimeType()).isEqualTo("image/jpeg");
        assertThat(bytes[0] & 0xff).isEqualTo(0xff);
        assertThat(bytes[1] & 0xff).isEqualTo(0xd8);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(bytes));
        assertThat(decoded.getWidth()).isEqualTo(1024);
        assertThat(decoded.getHeight()).isEqualTo(512);
        Color corner = new Color(decoded.getRGB(0, 0));
        assertThat(corner.getRed()).isGreaterThan(245);
        assertThat(corner.getGreen()).isGreaterThan(245);
        assertThat(corner.getBlue()).isGreaterThan(245);
        decoded.flush();
    }

    @Test
    void identifiesActualJpegRegardlessOfUntrustedMimeAndFilename() throws Exception {
        byte[] original = image("JPEG", 25, 40, false);
        var prepared = preprocessor.prepare(new MockMultipartFile("image", "misleading.txt", "text/plain", original));
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(prepared.base64())));
        assertThat(decoded.getWidth()).isEqualTo(25);
        assertThat(decoded.getHeight()).isEqualTo(40);
        assertThat(prepared.mimeType()).isEqualTo("image/jpeg");
        decoded.flush();
    }

    @Test
    void rejectsNonImageSpoofedJpegAndUnsupportedActualGif() throws Exception {
        expectError(new MockMultipartFile("image", "photo.jpg", "image/jpeg", "this is not an image".getBytes()),
                ErrorCode.AI_INVALID_IMAGE);
        expectError(new MockMultipartFile("image", "photo.png", "image/png", image("GIF", 2, 2, false)),
                ErrorCode.AI_INVALID_IMAGE);
    }

    @Test
    void rejectsEmptyAndDamagedImages() throws Exception {
        expectError(null, ErrorCode.AI_INVALID_IMAGE);
        expectError(new MockMultipartFile("image", new byte[0]), ErrorCode.AI_INVALID_IMAGE);
        byte[] png = image("PNG", 2, 2, false);
        expectError(new MockMultipartFile("image", "photo.png", "image/png", Arrays.copyOf(png, 33)),
                ErrorCode.AI_INVALID_IMAGE);
    }

    @Test
    void rejectsOversizedReportedSizeBeforeReadingFile() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(ImagePreprocessor.MAX_BYTES + 1);
        expectError(file, ErrorCode.AI_IMAGE_TOO_LARGE);
        verify(file, never()).getInputStream();
    }

    @Test
    void acceptsExactlyFiveMebibytesOfValidImageData() throws Exception {
        byte[] padded = Arrays.copyOf(image("JPEG", 2, 2, false), (int) ImagePreprocessor.MAX_BYTES);
        var prepared = preprocessor.prepare(new MockMultipartFile("image", "photo.jpg", "image/jpeg", padded));
        assertThat(prepared.base64()).isNotBlank();
    }

    @Test
    void boundsActualStreamWhenMultipartReportedSizeIsFalse() {
        byte[] oversized = new byte[(int) ImagePreprocessor.MAX_BYTES + 1];
        MockMultipartFile liar = new MockMultipartFile("image", "photo.jpg", "image/jpeg", oversized) {
            @Override public long getSize() { return 1; }
        };
        expectError(liar, ErrorCode.AI_IMAGE_TOO_LARGE);
    }

    @Test
    void rejectsImageWithHugeDimensionsBeforeAllocatingPixelBuffer() throws Exception {
        byte[] png = image("PNG", 2, 2, false);
        ByteBuffer header = ByteBuffer.wrap(png);
        header.putInt(16, 50000);
        header.putInt(20, 50000);
        CRC32 crc = new CRC32();
        crc.update(png, 12, 17);
        header.putInt(29, (int) crc.getValue());
        expectError(new MockMultipartFile("image", "large.png", "image/png", png), ErrorCode.AI_INVALID_IMAGE);
    }

    private void expectError(MultipartFile file, ErrorCode code) {
        assertThatThrownBy(() -> preprocessor.prepare(file))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private byte[] image(String format, int width, int height, boolean transparent) throws Exception {
        BufferedImage image = new BufferedImage(width, height,
                transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            if (!transparent) {
                var graphics = image.createGraphics();
                graphics.setColor(Color.BLUE);
                graphics.fillRect(0, 0, width, height);
                graphics.dispose();
            }
            assertThat(ImageIO.write(image, format, bytes)).isTrue();
            return bytes.toByteArray();
        } finally { image.flush(); }
    }
}
