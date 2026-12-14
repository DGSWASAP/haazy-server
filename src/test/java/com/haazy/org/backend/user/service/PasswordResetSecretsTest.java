package com.haazy.org.backend.user.service;

import static com.haazy.org.backend.user.service.PasswordResetSecrets.Stage.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class PasswordResetSecretsTest {
    @Test
    void leadingZeroPinIsBoundToTheAccountStageAndServerSecret() {
        byte[] key = new byte[32];
        var secrets = new PasswordResetSecrets(Base64.getEncoder().encodeToString(key));
        key[0] = 1;
        var rotated = new PasswordResetSecrets(Base64.getEncoder().encodeToString(key));
        String digest = secrets.hash(PIN, 1, "012345");
        assertThat(digest).isEqualTo(secrets.hash(PIN, 1, "012345"))
                .isNotEqualTo(secrets.hash(PIN, 1, "12345"))
                .isNotEqualTo(secrets.hash(PIN, 2, "012345"))
                .isNotEqualTo(secrets.hash(TOKEN, 1, "012345"))
                .isNotEqualTo(secrets.hash(LEGACY, 1, "012345"))
                .isNotEqualTo(rotated.hash(PIN, 1, "012345"));
    }
}
