package com.haazy.org.backend.user.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class WithdrawalAliasTest {

    @Test
    void fitsLegacySenderAndParticipantColumnsWithoutReusingAnAddress() {
        var first = User.builder().email("member@example.invalid").build();
        var second = User.builder().email(first.getEmail()).build();

        first.withdraw(Instant.EPOCH);
        second.withdraw(Instant.EPOCH);

        // Old chat_messages.sender and chat_room_participants.username are VARCHAR(50).
        assertThat(first.getEmail()).matches("withdrawn-[a-z0-9-]+@deleted[.]invalid")
                .hasSizeLessThanOrEqualTo(50);
        assertThat(second.getEmail()).isNotEqualTo(first.getEmail()).hasSizeLessThanOrEqualTo(50);
    }
}
