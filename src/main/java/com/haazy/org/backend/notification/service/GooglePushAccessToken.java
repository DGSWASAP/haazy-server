package com.haazy.org.backend.notification.service;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.haazy.org.backend.notification.config.PushProperties;

import java.io.*;
import java.nio.file.*;
import java.util.List;

public class GooglePushAccessToken implements FcmPushSender.AccessToken {
    private final PushProperties properties;
    private GoogleCredentials credentials;

    public GooglePushAccessToken(PushProperties properties) {
        this.properties = properties;
    }

    @Override
    public synchronized String get() throws IOException {
        if (credentials == null) {
            if (properties.getCredentialsFile().isBlank())
                credentials = GoogleCredentials.getApplicationDefault();
            else
                try (var input = Files.newInputStream(Path.of(properties.getCredentialsFile()))) {
                    credentials = ServiceAccountCredentials.fromStream(input);
                }
            credentials =
                    credentials.createScoped(
                            List.of("https://www.googleapis.com/auth/firebase.messaging"));
        }
        credentials.refreshIfExpired();
        if (credentials.getAccessToken() == null) credentials.refresh();
        return credentials.getAccessToken().getTokenValue();
    }

    @Override
    public synchronized void invalidate() {
        credentials = null;
    }
}
