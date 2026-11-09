package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.googleapis.auth.oauth2.GooglePublicKeysManager;
import com.google.api.client.json.gson.GsonFactory;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GoogleEmailVerifierTest {
    private KeyPair keys;
    private GoogleEmailVerifier verifier;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
        GooglePublicKeysManager keyManager = mock(GooglePublicKeysManager.class);
        when(keyManager.getJsonFactory()).thenReturn(GsonFactory.getDefaultInstance());
        when(keyManager.getPublicKeys()).thenReturn(List.of(keys.getPublic()));
        GoogleIdTokenVerifier delegate = new GoogleIdTokenVerifier.Builder(keyManager)
                .setAudience(List.of("test-client"))
                .setAcceptableTimeSkewSeconds(0).build();
        verifier = new GoogleEmailVerifier(delegate, true);
    }

    @Test
    void acceptsSignedVerifiedGmailAndNormalizesEmail() {
        var identity = verifier.verify(token("https://accounts.google.com", "test-client", 300, true,
                "Haazy@gmail.com", null, keys));
        assertThat(identity.email()).isEqualTo("haazy@gmail.com");
        assertThat(identity.subject()).isEqualTo("google-sub");
    }

    @Test
    void acceptsWorkspace() {
        assertThat(verifier.verify(token("accounts.google.com", "test-client", 300, true,
                "user@example.com", "example.com", keys)).email()).isEqualTo("user@example.com");
    }

    @Test
    void rejectsWrongAudienceIssuerExpiredAndUnverifiedTokens() {
        reject(token("https://accounts.google.com", "another-client", 300, true, "u@gmail.com", null, keys));
        reject(token("https://attacker.example", "test-client", 300, true, "u@gmail.com", null, keys));
        reject(token("https://accounts.google.com", "test-client", -60, true, "u@gmail.com", null, keys));
        reject(token("https://accounts.google.com", "test-client", 300, false, "u@gmail.com", null, keys));
        reject(token("https://accounts.google.com", "test-client", 300, true, "u@example.com", null, keys));
    }

    @Test
    void rejectsForgedSignature() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        reject(token("https://accounts.google.com", "test-client", 300, true,
                "u@gmail.com", null, generator.generateKeyPair()));
    }

    @Test
    void rejectsMalformedAndMissingTokens() {
        reject("invalid-token");
        reject("a.b.c");
        reject("");
        reject(null);
    }

    @Test
    void missingConfigurationFailsClosed() {
        assertThatThrownBy(() -> new GoogleEmailVerifier("").verify("token"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.GOOGLE_AUTH_UNAVAILABLE));
    }

    private void reject(String token) {
        assertThatThrownBy(() -> verifier.verify(token))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_GOOGLE_TOKEN));
    }

    private String token(String issuer, String audience, long expiresIn, boolean verified,
                         String email, String domain, KeyPair signer) {
        return Jwts.builder().issuer(issuer).audience().add(audience).and()
                .subject("google-sub").issuedAt(Date.from(Instant.now().minusSeconds(120)))
                .expiration(Date.from(Instant.now().plusSeconds(expiresIn)))
                .claim("email", email).claim("email_verified", verified).claim("hd", domain)
                .signWith(signer.getPrivate(), Jwts.SIG.RS256).compact();
    }
}
