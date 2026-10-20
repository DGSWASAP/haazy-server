package com.haazy.org.backend.security;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class NaverOAuthClient {

    private static final URI TOKEN_URI = URI.create("https://nid.naver.com/oauth2.0/token");
    private static final URI PROFILE_URI = URI.create("https://openapi.naver.com/v1/nid/me");

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public NaverOAuthClient(
            @Value("${naver.client-id:}") String clientId,
            @Value("${naver.client-secret:}") String clientSecret,
            @Value("${naver.redirect-uri:}") String redirectUri,
            ObjectMapper objectMapper
    ) {
        this.clientId = clientId.trim();
        this.clientSecret = clientSecret.trim();
        this.redirectUri = redirectUri.trim();
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean isConfigured() {
        return !clientId.isBlank() && !clientSecret.isBlank() && !redirectUri.isBlank();
    }

    public String authorizationUrl(String state) {
        requireConfigured();
        return UriComponentsBuilder.fromUriString("https://nid.naver.com/oauth2.0/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", redirectUri)
                .queryParam("state", state)
                .queryParam("auth_type", "reauthenticate")
                .build().encode(StandardCharsets.UTF_8).toUriString();
    }

    public VerifiedIdentity authenticate(String code, String state) {
        requireConfigured();
        try {
            return requestProfile(exchangeCode(code, state));
        } catch (BusinessException exception) {
            throw exception;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.NAVER_AUTH_UNAVAILABLE);
        } catch (IOException | IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.NAVER_AUTH_UNAVAILABLE);
        }
    }

    public VerifiedIdentity verifyAccessToken(String accessToken) {
        requireConfigured();
        if (accessToken == null || accessToken.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_NAVER_TOKEN);
        }
        try {
            return requestProfile(accessToken);
        } catch (BusinessException exception) {
            throw exception;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.NAVER_AUTH_UNAVAILABLE);
        } catch (IOException | IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.NAVER_AUTH_UNAVAILABLE);
        }
    }

    private VerifiedIdentity requestProfile(String accessToken)
            throws IOException, InterruptedException {
        HttpRequest profileRequest = HttpRequest.newBuilder(PROFILE_URI)
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + accessToken)
                .GET().build();
        HttpResponse<String> profileResponse = httpClient.send(
                profileRequest, HttpResponse.BodyHandlers.ofString());
        if (profileResponse.statusCode() != 200) {
            throw new BusinessException(ErrorCode.INVALID_NAVER_TOKEN);
        }
        JsonNode root = objectMapper.readTree(profileResponse.body());
        JsonNode profile = root.path("response");
        String subject = profile.path("id").asText("").trim();
        String email = profile.path("email").asText("").trim().toLowerCase(Locale.ROOT);
        if (!"00".equals(root.path("resultcode").asText())
                || subject.isBlank() || email.isBlank() || !email.contains("@")
                || email.length() > 254) {
            throw new BusinessException(ErrorCode.INVALID_NAVER_TOKEN);
        }
        return new VerifiedIdentity(subject, email);
    }

    private String exchangeCode(String code, String state) throws IOException, InterruptedException {
        String body = form("grant_type", "authorization_code")
                + "&" + form("client_id", clientId)
                + "&" + form("client_secret", clientSecret)
                + "&" + form("code", code)
                + "&" + form("state", state);
        HttpRequest tokenRequest = HttpRequest.newBuilder(TOKEN_URI)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> tokenResponse = httpClient.send(
                tokenRequest, HttpResponse.BodyHandlers.ofString());
        JsonNode token = objectMapper.readTree(tokenResponse.body());
        String accessToken = token.path("access_token").asText("");
        if (tokenResponse.statusCode() != 200 || accessToken.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_NAVER_TOKEN);
        }
        return accessToken;
    }

    private void requireConfigured() {
        if (!isConfigured()) throw new BusinessException(ErrorCode.NAVER_AUTH_UNAVAILABLE);
    }

    private String form(String name, String value) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public record VerifiedIdentity(String subject, String email) {
    }
}
