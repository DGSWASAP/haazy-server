package com.haazy.org.backend.activity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.point.entity.PointTransaction;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:activity-history;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class MyActivityHistoryIntegrationTest {

    private static final String ERRANDS = "/api/errands/me/history";
    private static final String POINTS = "/api/points/me/transactions";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired ErrandRepository errands;
    @Autowired PointTransactionRepository points;

    @Test
    void includesRequestedAndAssignedErrandsAndPreservesRequesterOnlyList() throws Exception {
        User me = createUser();
        User other = createUser();
        Errand requested = saveErrand(me, null);
        Errand assigned = saveErrand(other, me);
        saveErrand(other, null);
        String authorization = "Bearer " + jwt.createAccessToken(me);

        mvc.perform(get(ERRANDS).header("Authorization", authorization).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(assigned.getId()));
        mvc.perform(get(ERRANDS).header("Authorization", authorization).param("size", "1").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(requested.getId()));
        mvc.perform(get("/api/errands/me").header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(requested.getId()));
    }

    @Test
    void returnsOnlyMyPointTransactionsWithStableOrdering() throws Exception {
        User me = createUser();
        User other = createUser();
        LocalDateTime createdAt = LocalDateTime.of(2026, 1, 1, 12, 0);
        points.save(new PointTransaction(me, 500, "적립", createdAt));
        points.save(new PointTransaction(me, -200, "차감", createdAt));
        points.save(new PointTransaction(other, 100, "다른 사용자", createdAt));

        mvc.perform(get(POINTS).header("Authorization", "Bearer " + jwt.createAccessToken(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].amount").value(-200))
                .andExpect(jsonPath("$.content[1].amount").value(500));
    }

    @Test
    void historiesRequireAuthenticationAndValidatePageSize() throws Exception {
        String authorization = "Bearer " + jwt.createAccessToken(createUser());
        for (String path : new String[]{ERRANDS, POINTS}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", authorization).param("size", "101"))
                    .andExpect(status().isBadRequest());
            mvc.perform(get(path).header("Authorization", authorization))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").isEmpty());
        }
    }

    private User createUser() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.com")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
    }

    private Errand saveErrand(User requester, User performer) {
        Errand errand = new Errand(requester.getId(), 1L, "심부름", "테스트", 1000);
        if (performer != null) {
            ReflectionTestUtils.setField(errand, "performerId", performer.getId());
        }
        return errands.save(errand);
    }
}
