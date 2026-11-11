package com.haazy.org.backend.notification.config;

import com.haazy.org.backend.notification.service.*;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;

import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
@EnableConfigurationProperties(PushProperties.class)
public class PushConfig {
    @Bean
    public PushSender pushSender(PushProperties properties) {
        if (properties.isEnabled()
                && !properties.getProjectId().matches("[a-z][a-z0-9-]{4,61}[a-z0-9]"))
            throw new IllegalStateException("FCM project ID is required when push is enabled");
        return new FcmPushSender(
                properties,
                new GooglePushAccessToken(properties),
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                JsonMapper.builder().build());
    }
}
