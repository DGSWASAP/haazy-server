package com.haazy.org.backend.notification.entity;

import com.haazy.org.backend.settings.service.NotificationPreferenceService.Category;

import jakarta.persistence.*;

import lombok.Getter;

@Embeddable
@Getter
public class PushSwitches {
    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "chat_enabled", nullable = false)
    private boolean chatEnabled = true;

    @Column(name = "errand_enabled", nullable = false)
    private boolean errandEnabled = true;

    @Column(name = "chat_epoch", nullable = false)
    private long chatEpoch;

    @Column(name = "errand_epoch", nullable = false)
    private long errandEpoch;

    public boolean allows(Category category) {
        return enabled && (category == Category.CHAT ? chatEnabled : errandEnabled);
    }

    public long epoch(Category category) {
        return category == Category.CHAT ? chatEpoch : errandEpoch;
    }

    public void update(Boolean all, Boolean chat, Boolean errands) {
        if (all != null && enabled != all) {
            enabled = all;
            chatEpoch++;
            errandEpoch++;
        }
        if (chat != null && chatEnabled != chat) {
            chatEnabled = chat;
            chatEpoch++;
        }
        if (errands != null && errandEnabled != errands) {
            errandEnabled = errands;
            errandEpoch++;
        }
    }
}
