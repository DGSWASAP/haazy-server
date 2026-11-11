package com.haazy.org.backend.notification.config;

import jakarta.validation.constraints.*;

import lombok.*;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Validated
@ConfigurationProperties("app.push")
public class PushProperties {
    private boolean enabled;
    private String projectId = "";
    private String credentialsFile = "";

    @Min(1)
    @Max(16)
    private int parallelism = 4;

    @Min(1)
    @Max(20)
    private int maxAttempts = 8;

    @Min(60)
    @Max(3600)
    private int leaseSeconds = 120;

    @Min(60)
    @Max(86400)
    private int ttlSeconds = 86400;

    @Min(1)
    @Max(365)
    private int staleDays = 90;

    @Min(1)
    @Max(365)
    private int retentionDays = 30;
}
