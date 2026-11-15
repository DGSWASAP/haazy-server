package com.haazy.org.backend.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.point.entity.ErrandPointHold;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:withdrawal-preview;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class WithdrawalPreviewIntegrationTest {

    private static final String PATH = "/api/users/me/withdrawal";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PointTransactionRepository points;
    @Autowired ErrandRepository errands;
    @Autowired ErrandPointHoldRepository holds;
    @Autowired JwtProvider jwt;

    @Test
    void rejectsUnauthenticatedRequest() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    void returnsOnlyAuthenticatedMembersCurrentBalance() throws Exception {
        User owner = user();
        User other = user();
        points.save(new PointTransaction(owner, 100, "테스트 적립", LocalDateTime.now()));
        points.save(new PointTransaction(other, 900, "테스트 적립", LocalDateTime.now()));
        errands.save(new Errand(other.getId(), 1L, "다른 회원의 심부름", "", 0));

        mvc.perform(get(PATH).header("Authorization", token(owner)).param("userId", other.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.pointBalance").value(100))
                .andExpect(jsonPath("$.blockers").isEmpty());

        points.save(new PointTransaction(owner, -25, "테스트 차감", LocalDateTime.now()));
        mvc.perform(get(PATH).header("Authorization", token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pointBalance").value(75));
    }

    @Test
    void reportsOpenErrandsAndReservedPointsWithoutCancellingThem() throws Exception {
        User owner = user();
        User requester = user();
        Errand matching = errands.save(new Errand(owner.getId(), 1L, "모집 중", "", 0));
        Errand assigned = new Errand(requester.getId(), 1L, "수행 중", "", 0);
        assigned.assignFundedPerformer(owner.getId());
        errands.save(assigned);
        ErrandPointHold hold = new ErrandPointHold(assigned.getId(), requester.getId(), 0);
        hold.assign(owner.getId());
        holds.save(hold);

        mvc.perform(get(PATH).header("Authorization", token(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.blockers", contains(
                        "ERRAND_MATCHING", "ERRAND_UNFINISHED", "POINT_HOLD_OR_SETTLEMENT_PENDING")));

        assertThat(errands.findById(matching.getId()).orElseThrow().getStatus()).isEqualTo("MATCHING");
        assertThat(errands.findById(assigned.getId()).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
    }

    private User user() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.com")
                .password("test-only-placeholder").name("테스트").nickname("테스트").grade(UserGrade.BRONZE).build());
    }

    private String token(User user) {
        return "Bearer " + jwt.createAccessToken(user);
    }
}
