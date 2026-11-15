package com.haazy.org.backend.image.service;

import java.awt.geom.AffineTransform;

/** Reads only the bounded EXIF orientation field; all metadata is discarded on encoding. */
final class ImageOrientation {
    private ImageOrientation() {}

    static int read(byte[] bytes) {
        if (bytes.length < 4 || (bytes[0] & 0xff) != 0xff || (bytes[1] & 0xff) != 0xd8) return 1;
        int position = 2;
        while (position + 4 <= bytes.length) {
            if ((bytes[position++] & 0xff) != 0xff) return 1;
            while (position < bytes.length && (bytes[position] & 0xff) == 0xff) position++;
            if (position >= bytes.length) return 1;
            int marker = bytes[position++] & 0xff;
            if (marker == 0xda || marker == 0xd9) return 1;
            if (marker == 0x01 || marker >= 0xd0 && marker <= 0xd7) continue;
            if (position + 2 > bytes.length) return 1;
            int length = unsignedShort(bytes, position, false);
            if (length < 2 || length > bytes.length - position) return 1;
            int data = position + 2;
            if (marker == 0xe1 && length >= 16 && bytes[data] == 'E' && bytes[data + 1] == 'x'
                    && bytes[data + 2] == 'i' && bytes[data + 3] == 'f'
                    && bytes[data + 4] == 0 && bytes[data + 5] == 0) {
                return readTiff(bytes, data + 6, position + length);
            }
            position += length;
        }
        return 1;
    }

    private static int readTiff(byte[] bytes, int start, int end) {
        boolean little = bytes[start] == 'I' && bytes[start + 1] == 'I';
        if (!little && !(bytes[start] == 'M' && bytes[start + 1] == 'M')) return 1;
        if (unsignedShort(bytes, start + 2, little) != 42) return 1;
        long offset = unsignedInt(bytes, start + 4, little);
        if (offset < 8 || offset > end - start - 2L) return 1;
        int directory = start + (int) offset;
        int count = unsignedShort(bytes, directory, little);
        int entry = directory + 2;
        for (int index = 0; index < count && entry <= end - 12; index++, entry += 12) {
            if (unsignedShort(bytes, entry, little) == 0x0112
                    && unsignedShort(bytes, entry + 2, little) == 3
                    && unsignedInt(bytes, entry + 4, little) == 1) {
                int orientation = unsignedShort(bytes, entry + 8, little);
                return orientation >= 1 && orientation <= 8 ? orientation : 1;
            }
        }
        return 1;
    }

    private static int unsignedShort(byte[] bytes, int offset, boolean little) {
        int first = bytes[offset] & 0xff;
        int second = bytes[offset + 1] & 0xff;
        return little ? first | second << 8 : first << 8 | second;
    }

    private static long unsignedInt(byte[] bytes, int offset, boolean little) {
        long first = unsignedShort(bytes, offset, little);
        long second = unsignedShort(bytes, offset + 2, little);
        return little ? first | second << 16 : first << 16 | second;
    }

    static AffineTransform transform(int orientation, int width, int height) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
            default -> new AffineTransform();
        };
    }
}
