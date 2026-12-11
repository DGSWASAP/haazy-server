package com.haazy.org.backend.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityPostDto.CreateRequest;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:post-moderation;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class PostModerationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JwtProvider jwt;
    @Autowired UserRepository users;
    @Autowired CommunityPostService posts;
    @Autowired CommunityCommentService comments;
    @Autowired CommunityLikeService likes;
    @Autowired JdbcTemplate jdbc;

    @Test
    void hidingStopsPublicReadsAndWritesAndRestoringRecoversTheSamePost() throws Exception {
        var author = user(UserGrade.BRONZE);
        var other = user(UserGrade.BRONZE);
        var admin = user(UserGrade.ADMIN);
        jdbc.update("MERGE INTO categories (id, name, type) KEY (id) VALUES (9931, '검토', 'COMMUNITY')");
        var jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(5, 5, BufferedImage.TYPE_INT_RGB), "jpeg", jpeg);
        var post = posts.createWithPhotos(author.getId(), new CreateRequest(9931L, "검토 대상", "원본"),
                List.of(new MockMultipartFile("photos", "sample.jpg", "image/jpeg", jpeg.toByteArray())));
        var photo = post.imageUrls().getFirst();
        String path = "/community/posts/" + post.id();
        String adminPath = "/api/admin" + path;
        String actionPath = adminPath + "/moderation";
        var comment = comments.create(post.id(), other.getId(), new Request("보존할 댓글"));
        likes.like(post.id(), other.getId());

        var requestId = UUID.randomUUID().toString();
        String hide = "{\"requestId\":\"" + requestId + "\",\"rule\":\"개인정보 공개 금지\",\"reason\":\"학생 정보 노출 검토\"}";
        mvc.perform(json(post(actionPath), other, hide)).andExpect(status().isForbidden());
        mvc.perform(auth(delete(path), admin)).andExpect(status().isForbidden());
        mvc.perform(json(post(actionPath), admin, hide.replace("개인정보 공개 금지", "  ")))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post(actionPath), admin, hide))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canRestore").value(true));

        mvc.perform(auth(get("/community/posts"), other)).andExpect(jsonPath("$").isEmpty());
        for (String resource : List.of(path, photo, path + "/comments", path + "/likes/count",
                path + "/comments/" + comment.id() + "/replies")) {
            mvc.perform(auth(get(resource), other)).andExpect(status().isNotFound());
        }
        mvc.perform(json(patch(path), author, "{\"title\":\"수정\",\"content\":\"내용\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(json(patch(path + "/comments/" + comment.id()), other, "{\"content\":\"수정\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(auth(delete(path + "/likes"), other)).andExpect(status().isNotFound());
        mvc.perform(auth(get("/api/admin" + photo), other)).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/admin" + photo), admin)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(auth(get(adminPath), admin)).andExpect(jsonPath("$.content").value("원본"));

        String mine = "/api/users/me/community-moderation";
        mvc.perform(auth(get(mine), other)).andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(auth(get(mine), author)).andExpect(jsonPath("$.content[0].reason").value("학생 정보 노출 검토"))
                .andExpect(jsonPath("$.content[0].hiddenBy").doesNotExist());

        mvc.perform(json(post(actionPath), admin, hide)).andExpect(status().isOk());
        Long action = jdbc.queryForObject("select id from community_post_moderation where post_id=?", Long.class, post.id());
        String restore = actionPath + "/" + action + "/restore";
        mvc.perform(json(post(restore), admin, "{\"reason\":\"개인정보 노출 아님을 확인\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.restoredBy").value(admin.getId()));
        mvc.perform(auth(get(photo), other)).andExpect(status().isOk());
        mvc.perform(auth(get(path + "/comments"), other)).andExpect(jsonPath("$[0].content").value("보존할 댓글"));
        assertThat(likes.count(post.id())).isEqualTo(1);
        mvc.perform(auth(get(mine), author)).andExpect(jsonPath("$.content[0].restoredAt").isNotEmpty());

        mvc.perform(json(post(actionPath), admin, hide)).andExpect(status().isOk());
        mvc.perform(auth(get(path), other)).andExpect(status().isOk());
        String newHide = hide.replace(requestId, UUID.randomUUID().toString());
        mvc.perform(json(post(actionPath), admin, newHide)).andExpect(status().isOk());
        mvc.perform(json(post(restore), admin, "{\"reason\":\"이전 요청\"}")).andExpect(status().isConflict());
        mvc.perform(auth(get(path), other)).andExpect(status().isNotFound());
        mvc.perform(auth(delete(path), author)).andExpect(status().isNoContent());
        mvc.perform(auth(get("/api/admin/community/moderation"), admin))
                .andExpect(jsonPath("$.content[0].canRestore").value(false));
    }

    @Test
    void migrationKeepsExistingPostsVisibleAndPreservesModerationWhenRepeated() throws Exception {
        try (var db = DriverManager.getConnection("jdbc:h2:mem:moderation-migration;MODE=MariaDB");
                var sql = db.createStatement()) {
            sql.execute("create table community_posts(id bigint primary key)");
            sql.execute("insert into community_posts values(1)");
            var migration = new FileSystemResource("docs/sql/community-post-moderation.sql");
            ScriptUtils.executeSqlScript(db, migration);
            try (var rows = sql.executeQuery("select hidden from community_posts where id=1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getBoolean("hidden")).isFalse();
            }
            sql.execute("update community_posts set hidden=true where id=1");
            ScriptUtils.executeSqlScript(db, migration);
            try (var rows = sql.executeQuery("select hidden from community_posts where id=1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getBoolean("hidden")).isTrue();
            }
        }
    }

    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .password("test-placeholder").name("회원").nickname("회원").grade(grade).build());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, User user) {
        return request.header("Authorization", "Bearer " + jwt.createAccessToken(user));
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, User user, String content) {
        return auth(request, user).contentType(MediaType.APPLICATION_JSON).content(content);
    }
}
