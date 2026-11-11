package com.haazy.org.backend.notification.entity;

import com.haazy.org.backend.settings.service.NotificationPreferenceService.Category;

public final class PushTypes {
    private PushTypes() {}

    public enum Platform {
        ANDROID,
        IOS
    }

    public enum Kind {
        CHAT_MESSAGE,
        ERRAND_APPLICATION,
        ERRAND_SELECTED,
        ERRAND_COMPLETION_REQUESTED,
        ERRAND_CANCELLATION_REQUESTED,
        ERRAND_REVIEW_REQUIRED,
        ERRAND_REVIEW_OPINION,
        ERRAND_COMPLETED,
        ERRAND_CANCELLED;

        public Category category() {
            return this == CHAT_MESSAGE ? Category.CHAT : Category.ERRAND;
        }
    }

    public enum DeliveryState {
        PENDING,
        SENDING,
        ACCEPTED,
        RETRY,
        FAILED,
        SKIPPED,
        EXPIRED
    }
}
