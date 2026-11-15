package com.haazy.org.backend.image.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockMultipartFile;

class ImageProcessorTest {
    private final ImageProcessor images = new ImageProcessor();
    private static final String PRIVATE_METADATA = "private-gps-metadata-for-test";

    @ParameterizedTest
    @CsvSource({
            "1, R, G, B, Y", "2, G, R, Y, B", "3, Y, B, G, R", "4, B, Y, R, G",
            "5, R, B, G, Y", "6, B, R, Y, G", "7, Y, G, B, R", "8, G, Y, R, B"
    })
    void appliesCameraOrientationBeforeDroppingExifAndGps(int orientation, String topLeft, String topRight,
                                                         String bottomLeft, String bottomRight) throws Exception {
        byte[] original = withExif(orientation, ByteOrder.LITTLE_ENDIAN, 8);
        var prepared = images.prepare(file(original), 2048);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(prepared.bytes()));
        try {
            assertThat(prepared.width()).isEqualTo(orientation >= 5 ? 40 : 80);
            assertThat(prepared.height()).isEqualTo(orientation >= 5 ? 80 : 40);
            assertColor(decoded, 10, 10, topLeft);
            assertColor(decoded, decoded.getWidth() - 11, 10, topRight);
            assertColor(decoded, 10, decoded.getHeight() - 11, bottomLeft);
            assertColor(decoded, decoded.getWidth() - 11, decoded.getHeight() - 11, bottomRight);
            String encoded = new String(prepared.bytes(), StandardCharsets.ISO_8859_1);
            assertThat(encoded).doesNotContain("Exif", PRIVATE_METADATA);
        } finally { decoded.flush(); }
    }

    @Test
    void supportsBigEndianExifAndScalesTheRotatedImage() throws Exception {
        var prepared = images.prepare(file(withExif(6, ByteOrder.BIG_ENDIAN, 8)), 20);
        assertThat(prepared.width()).isEqualTo(10);
        assertThat(prepared.height()).isEqualTo(20);
    }

    @Test
    void ignoresOutOfBoundsExifOffsetsWithoutFailingAValidImage() throws Exception {
        var prepared = images.prepare(file(withExif(6, ByteOrder.LITTLE_ENDIAN, Integer.MAX_VALUE)), 2048);
        assertThat(prepared.width()).isEqualTo(80);
        assertThat(prepared.height()).isEqualTo(40);
    }

    private MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("image", "photo.jpg", "image/jpeg", bytes);
    }

    private byte[] withExif(int orientation, ByteOrder order, int directoryOffset) throws Exception {
        BufferedImage image = new BufferedImage(80, 40, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(Color.RED); graphics.fillRect(0, 0, 40, 20);
        graphics.setColor(Color.GREEN); graphics.fillRect(40, 0, 40, 20);
        graphics.setColor(Color.BLUE); graphics.fillRect(0, 20, 40, 20);
        graphics.setColor(Color.YELLOW); graphics.fillRect(40, 20, 40, 20);
        graphics.dispose();
        byte[] jpeg;
        try (var encoded = new ByteArrayOutputStream()) {
            assertThat(ImageIO.write(image, "JPEG", encoded)).isTrue();
            jpeg = encoded.toByteArray();
        } finally { image.flush(); }
        var tiff = ByteBuffer.allocate(26).order(order);
        tiff.put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M'));
        tiff.put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M'));
        tiff.putShort((short) 42).putInt(directoryOffset).putShort((short) 1);
        tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1);
        tiff.putShort((short) orientation).putShort((short) 0).putInt(0);
        byte[] privateData = PRIVATE_METADATA.getBytes(StandardCharsets.US_ASCII);
        var segment = ByteBuffer.allocate(2 + 2 + 6 + 26 + privateData.length);
        segment.put((byte) 0xff).put((byte) 0xe1).putShort((short) (segment.capacity() - 2));
        segment.put(new byte[] {'E', 'x', 'i', 'f', 0, 0}).put(tiff.array()).put(privateData);
        var result = new ByteArrayOutputStream();
        result.write(jpeg, 0, 2);
        result.write(segment.array());
        result.write(jpeg, 2, jpeg.length - 2);
        return result.toByteArray();
    }

    private void assertColor(BufferedImage image, int x, int y, String expected) {
        Color actual = new Color(image.getRGB(x, y));
        Color target = switch (expected) {
            case "R" -> Color.RED;
            case "G" -> Color.GREEN;
            case "B" -> Color.BLUE;
            case "Y" -> Color.YELLOW;
            default -> throw new IllegalArgumentException(expected);
        };
        assertThat(actual.getRed()).isBetween(Math.max(0, target.getRed() - 40), Math.min(255, target.getRed() + 40));
        assertThat(actual.getGreen()).isBetween(Math.max(0, target.getGreen() - 40), Math.min(255, target.getGreen() + 40));
        assertThat(actual.getBlue()).isBetween(Math.max(0, target.getBlue() - 40), Math.min(255, target.getBlue() + 40));
    }
}
