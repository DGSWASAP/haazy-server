package com.haazy.org.backend.notification.dto;

import com.haazy.org.backend.notification.entity.*;
import com.haazy.org.backend.notification.entity.PushTypes.Platform;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.UUID;

public final class NotificationDto {
    private NotificationDto() {}

    @Schema(name = "PushDeviceRegistration")
    public record Register(
            @NotNull Platform platform,
            @NotBlank
                    @Size(max = 4096)
                    @Schema(description = "Firebase SDK가 발급한 FCM 토큰. APNs 토큰을 직접 보내지 않습니다.")
                    String token) {
        @Override
        public String toString() {
            return "PushDeviceRegistration[platform=" + platform + ",token=<redacted>]";
        }
    }

    @Schema(name = "PushPreferenceUpdate", description = "수정할 필드만 전송합니다. 최소 한 개 필요")
    public record Update(Boolean enabled, Boolean chatEnabled, Boolean errandEnabled) {
        public boolean empty() {
            return enabled == null && chatEnabled == null && errandEnabled == null;
        }
    }

    @Schema(name = "PushDevice")
    public record Device(
            UUID installationId,
            Platform platform,
            boolean registered,
            boolean enabled,
            boolean chatEnabled,
            boolean errandEnabled,
            Instant updatedAt,
            @Schema(description = "서버에서 FCM 발송을 켰는지 여부") boolean dispatchEnabled) {
        public static Device from(PushDevice d, boolean registered, boolean dispatchEnabled) {
            var s = d.getSwitches();
            return new Device(
                    UUID.fromString(d.getInstallationId()),
                    d.getPlatform(),
                    registered,
                    s.isEnabled(),
                    s.isChatEnabled(),
                    s.isErrandEnabled(),
                    d.getUpdatedAt(),
                    dispatchEnabled);
        }
    }
}
