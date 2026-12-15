package com.haazy.org.backend.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.lost.entity.LostItem;
import com.haazy.org.backend.lost.entity.LostItemType;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:board-safety;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@Transactional
class BoardSafetyIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired EntityManager entityManager;
    @Autowired JsonMapper json;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired CommunityPostRepository posts;
    @Autowired LostItemRepository lostItems;
    @Autowired JdbcTemplate jdbc;
    private User owner;
    private String authorization;

    @BeforeEach
    void seed() {
        owner = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@board.test")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
        authorization = "Bearer " + jwt.createAccessToken(owner);
        jdbc.update("insert into categories(id,name,type) values(2,'커뮤니티','COMMUNITY'),(3,'분실물','LOST')");
    }

    @Test
    void communityCreationTimesMatchThePersistedPostAndComment() throws Exception {
        String path = "/community/posts";
        var postBody = Map.of("categoryId", 2, "title", "일정", "content", "모임 안내");
        var created = json.readTree(mvc.perform(post(path).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(postBody)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray());
        String detail = path + "/" + created.get("id").longValue();
        var comment = json.readTree(mvc.perform(post(detail + "/comments").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("content", "확인"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray());

        entityManager.flush();
        entityManager.clear();
        mvc.perform(get(detail).header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.createdAt").value(created.get("createdAt").stringValue()));
        mvc.perform(get(detail + "/comments").header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].createdAt").value(comment.get("createdAt").stringValue()));
    }

    @Test
    void communityContentHasTheSameLimitOnCreateAndUpdate() throws Exception {
        checkContentBoundary("/community/posts", Map.of("categoryId", 2, "title", "제목"));
    }

    @Test
    void lostContentHasTheSameLimitOnCreateAndUpdate() throws Exception {
        checkContentBoundary("/lost/items", Map.of("categoryId", 3, "title", "제목", "type", "LOST",
                "location", "본관", "occurredDate", "2026-10-13"));
    }

    @Test
    void bothListsAreBoundedAndPageConsistentlyWhenTimestampsMatch() throws Exception {
        LocalDateTime createdAt = LocalDateTime.of(2026, 10, 13, 12, 0);
        var postIds = new ArrayList<Long>();
        var lostIds = new ArrayList<Long>();
        for (int i = 0; i < 25; i++) {
            postIds.add(posts.save(CommunityPost.builder().authorId(owner.getId()).categoryId(2L)
                    .title("제목").content("내용").createdAt(createdAt).build()).getId());
            lostIds.add(lostItems.save(LostItem.builder().authorId(owner.getId()).categoryId(3L)
                    .type(LostItemType.LOST).title("제목").content("내용").location("본관")
                    .occurredDate(LocalDate.of(2026, 10, 13)).createdAt(createdAt).build()).getId());
        }
        posts.flush();
        lostItems.flush();
        checkPages("/community/posts", postIds);
        checkPages("/lost/items", lostIds);
    }

    @Test
    void invalidPageSizesAndPageNumbersAreRejected() throws Exception {
        for (String path : List.of("/community/posts", "/lost/items")) {
            for (String[] parameter : List.of(new String[]{"size", "0"}, new String[]{"size", "101"},
                    new String[]{"page", "-1"}, new String[]{"page", "abc"})) {
                mvc.perform(get(path).header("Authorization", authorization).param(parameter[0], parameter[1]))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            }
        }
    }

    private void checkPages(String path, List<Long> ids) throws Exception {
        mvc.perform(get(path).header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(20))
                .andExpect(jsonPath("$[0].id").value(ids.get(24)));
        mvc.perform(get(path).header("Authorization", authorization).param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].id").value(ids.get(4)));
        mvc.perform(get(path).header("Authorization", authorization).param("size", "100"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(25));
        // Exactly five full arrays. Only the next request tells the client there are no more.
        mvc.perform(get(path).header("Authorization", authorization).param("size", "5").param("page", "4"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(5)).andExpect(jsonPath("$[4].id").value(ids.get(0)));
        mvc.perform(get(path).header("Authorization", authorization).param("size", "5").param("page", "5"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(path).header("Authorization", authorization).param("page", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    private void checkContentBoundary(String path, Map<String, Object> fields) throws Exception {
        var body = new java.util.HashMap<>(fields);
        body.put("content", "가".repeat(10_000));
        String response = mvc.perform(post(path).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = json.readTree(response).get("id").asLong();
        mvc.perform(patch(path + "/" + id).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk());
        body.put("content", "가".repeat(10_001));
        mvc.perform(post(path).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(patch(path + "/" + id).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
