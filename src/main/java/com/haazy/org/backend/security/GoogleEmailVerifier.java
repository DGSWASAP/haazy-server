package com.haazy.org.backend.security;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class GoogleEmailVerifier {

    private final GoogleIdTokenVerifier verifier;
    private final boolean configured;

    @Autowired
    public GoogleEmailVerifier(@Value("${google.client-id:}") String clientId) {
        this(new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(List.of(clientId.trim()))
                .setAcceptableTimeSkewSeconds(0)
                .build(), !clientId.isBlank());
    }

    GoogleEmailVerifier(GoogleIdTokenVerifier verifier, boolean configured) {
        this.verifier = verifier;
        this.configured = configured;
    }

    public VerifiedEmail verify(String token) {
        if (!configured) {
            throw new BusinessException(ErrorCode.GOOGLE_AUTH_UNAVAILABLE);
        }
        if (token == null || token.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_TOKEN);
        }

        GoogleIdToken parsed;
        try {
            parsed = GoogleIdToken.parse(GsonFactory.getDefaultInstance(), token);
        } catch (IOException | IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_TOKEN);
        }
        GoogleIdToken verified;
        try {
            // Google 공개키 서명, issuer, audience, 만료를 공식 라이브러리로 검증한다.
            verified = verifier.verify(parsed) ? parsed : null;
        } catch (IOException | GeneralSecurityException exception) {
            throw new BusinessException(ErrorCode.GOOGLE_AUTH_UNAVAILABLE);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_TOKEN);
        }
        if (verified == null) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_TOKEN);
        }

        GoogleIdToken.Payload payload = verified.getPayload();
        String email = payload.getEmail();
        String subject = payload.getSubject();
        if (!Boolean.TRUE.equals(payload.getEmailVerified()) || email == null
                || email.isBlank() || email.length() > 254
                || subject == null || subject.isBlank() || subject.length() > 255) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_TOKEN);
        }
        email = email.trim().toLowerCase(Locale.ROOT);
        // Google이 소유권을 보증하는 Gmail 및 Workspace 이메일만 허용한다.
        if (!email.endsWith("@gmail.com")
                && (payload.getHostedDomain() == null || payload.getHostedDomain().isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_TOKEN);
        }
        return new VerifiedEmail(subject, email);
    }

    public record VerifiedEmail(String subject, String email) {
    }
}
