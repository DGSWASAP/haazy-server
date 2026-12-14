package com.haazy.org.backend.user.service;

import io.jsonwebtoken.io.Decoders;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class PasswordResetSecrets {
    enum Stage { LEGACY, PIN, TOKEN }

    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private final SecureRandom random = new SecureRandom();
    private final byte[] resetKey;

    PasswordResetSecrets(@Value("${jwt.secret}") String secret) {
        // Derive a dedicated key shared by all replicas. Never use the JWT signer for reset proofs.
        resetKey = mac(Decoders.BASE64.decode(secret), "haazy/password-reset/v1");
    }

    String generate(Stage stage) {
        if (stage == Stage.PIN) return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        byte[] bytes = new byte[stage == Stage.LEGACY ? 16 : 32];
        random.nextBytes(bytes);
        return stage == Stage.LEGACY ? HexFormat.of().formatHex(bytes) : BASE64.encodeToString(bytes);
    }

    String hash(Stage stage, long userId, String value) {
        if (stage == Stage.LEGACY) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(value.getBytes(StandardCharsets.US_ASCII)));
            } catch (GeneralSecurityException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
        // Tagged digests fit the existing 64-character column and cannot equal a legacy hex digest.
        String prefix = stage == Stage.PIN ? "pin1:" : "token1:";
        return prefix + BASE64.encodeToString(mac(resetKey, prefix + userId + ":" + value));
    }

    private static byte[] mac(byte[] key, String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(input.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
