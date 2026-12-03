package com.haazy.org.backend.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.notice.repository.NoticeRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:notices;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class NoticeIntegrationTest {
    private static final String NOTICES = "/api/notices";
    private static final String ADMIN = "/api/admin/notices";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired NoticeRepository notices;
    @Autowired JwtProvider jwt;

    private User member;
    private User admin;

    @BeforeEach
    void seed() {
        notices.deleteAllInBatch();
        member = user(UserGrade.BRONZE);
        admin = user(UserGrade.ADMIN);
    }

    @Test
    void adminWritesUpdatesAndDeletesAndMembersReadNewestFirst() throws Exception {
        String location = mvc.perform(json(admin, post(ADMIN), body("  첫 공지  ", "내용 1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("첫 공지"))
                .andReturn().getResponse().getHeader("Location");
        long first = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
        mvc.perform(json(admin, post(ADMIN), body("둘째 공지", "내용 2"))).andExpect(status().isCreated());

        mvc.perform(auth(member, get(NOTICES)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].title").value("둘째 공지"))
                .andExpect(jsonPath("$.content[1].title").value("첫 공지"))
                .andExpect(jsonPath("$.content[0].content").doesNotExist());
        mvc.perform(auth(member, get(location)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("내용 1"));

        mvc.perform(json(admin, put(ADMIN + "/" + first), body("고친 공지", "고친 내용")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("고친 공지"));
        var saved = notices.findById(first).orElseThrow();
        assertThat(saved.getContent()).isEqualTo("고친 내용");
        assertThat(saved.getUpdatedAt()).isAfterOrEqualTo(saved.getCreatedAt());

        mvc.perform(auth(admin, delete(ADMIN + "/" + first))).andExpect(status().isNoContent());
        mvc.perform(auth(member, get(location)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTICE_NOT_FOUND"));
        mvc.perform(auth(admin, delete(ADMIN + "/" + first)))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyAdministratorsCanWriteAndOnlyMembersCanRead() throws Exception {
        mvc.perform(get(NOTICES)).andExpect(status().isUnauthorized());
        mvc.perform(json(member, post(ADMIN), body("제목", "내용"))).andExpect(status().isForbidden());
        Long id = create();
        mvc.perform(json(member, put(ADMIN + "/" + id), body("제목", "내용"))).andExpect(status().isForbidden());
        mvc.perform(auth(member, delete(ADMIN + "/" + id))).andExpect(status().isForbidden());
        assertThat(notices.findById(id).orElseThrow().getTitle()).isEqualTo("제목");
    }

    @Test
    void demotedAdministratorWithAnOldTokenCannotWrite() throws Exception {
        String token = jwt.createAccessToken(admin);
        admin.update(admin.getName(), admin.getNickname(), UserGrade.BRONZE);
        users.saveAndFlush(admin);

        mvc.perform(post(ADMIN).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body("제목", "내용")))
                .andExpect(status().is4xxClientError());
        assertThat(notices.count()).isZero();
    }

    @Test
    void blankOrTooLongValuesAreRejected() throws Exception {
        mvc.perform(json(admin, post(ADMIN), body("   ", "내용"))).andExpect(status().isBadRequest());
        mvc.perform(json(admin, post(ADMIN), body("가".repeat(101), "내용"))).andExpect(status().isBadRequest());
        mvc.perform(json(admin, post(ADMIN), body("제목", "가".repeat(5001)))).andExpect(status().isBadRequest());
        mvc.perform(json(admin, post(ADMIN), "{}")).andExpect(status().isBadRequest());
        mvc.perform(auth(member, get(NOTICES).param("size", "101"))).andExpect(status().isBadRequest());
        assertThat(notices.count()).isZero();
    }

    @Test
    void lengthLimitsAreCheckedAfterTrimmingSurroundingWhitespace() throws Exception {
        String title = "가".repeat(100);
        String content = "나".repeat(5000);
        String body = "{\"title\":\"  %s\\n\",\"content\":\"\\n%s  \"}".formatted(title, content);
        mvc.perform(json(admin, post(ADMIN), body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.content").value(content));
    }

    private Long create() throws Exception {
        String location = mvc.perform(json(admin, post(ADMIN), body("제목", "내용")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");
        return Long.valueOf(location.substring(location.lastIndexOf('/') + 1));
    }

    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder()
                .email(UUID.randomUUID() + "@example.com")
                .name("테스트 이름")
                .nickname("테스트 닉네임")
                .password("unused")
                .grade(grade)
                .build());
    }

    private MockHttpServletRequestBuilder auth(User actor, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + jwt.createAccessToken(actor));
    }

    private MockHttpServletRequestBuilder json(User actor, MockHttpServletRequestBuilder request, String body) {
        return auth(actor, request).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String body(String title, String content) {
        return "{\"title\":\"%s\",\"content\":\"%s\"}".formatted(title, content);
    }
}
