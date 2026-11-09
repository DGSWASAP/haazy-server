package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@DataJpaTest
@Import({RefreshSessionService.class, JwtProvider.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RefreshSessionServiceTest {

    @Autowired private UserRepository users;
    @Autowired private RefreshSessionService sessions;
    @Autowired private JwtProvider jwt;
    @Autowired private JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void refreshCommitsDeletionOfTheDeadSessionAndItsReplayRecords(boolean expired) {
        User user = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@dgsw.hs.kr")
                .name("이름").nickname("별명").password("unused").grade(UserGrade.BRONZE).build());
        var issued = sessions.issue(user);
        var rotated = sessions.refresh(issued.refreshToken());
        Long id = jwt.getPrincipal(jwt.parseClaims(rotated.accessToken())).sessionId();
        assertThat(countReplayRecords(id)).isEqualTo(1);
        if (expired) {
            jdbc.update("update refresh_sessions set expires_at = ? where id = ?",
                    Timestamp.from(Instant.now().minusSeconds(60)), id);
        } else {
            jdbc.update("update users set security_version = security_version + 1 where id = ?", user.getId());
        }

        assertThatThrownBy(() -> sessions.refresh(rotated.refreshToken()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN));

        assertThat(jdbc.queryForObject("select count(*) from refresh_sessions where id = ?", Integer.class, id))
                .isZero();
        assertThat(countReplayRecords(id)).isZero();
    }

    private int countReplayRecords(Long id) {
        return jdbc.queryForObject("select count(*) from consumed_refresh_tokens where session_id = ?",
                Integer.class, id);
    }
}
