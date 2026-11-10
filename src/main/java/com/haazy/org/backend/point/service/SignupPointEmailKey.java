package com.haazy.org.backend.point.service;

import com.haazy.org.backend.user.service.EmailNormalizer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class SignupPointEmailKey {
    private static final String PREFIX = "haazy:signup-points:v1:";

    private SignupPointEmailKey() {}

    public static String of(String email) {
        try {
            byte[] input = (PREFIX + EmailNormalizer.normalize(email)).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
