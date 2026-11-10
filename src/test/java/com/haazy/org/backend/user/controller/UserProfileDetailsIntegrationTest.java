package com.haazy.org.backend.user.controller;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.dto.UserProfileDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;
import com.haazy.org.backend.user.service.UserProfileService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:profile-details;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000")
@AutoConfigureMockMvc
class UserProfileDetailsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PointTransactionRepository points;
    @Autowired ErrandRepository errands;
    @Autowired CommunityPostRepository posts;
    @Autowired JwtProvider jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserProfileService profiles;
    @Autowired RefreshSessionService sessions;

    User owner;
    User other;
    String token;

    @BeforeEach
    void seed() {
        owner = user(UserGrade.BRONZE);
        other = user(UserGrade.GOLD);
        token = bearer(owner);
    }

    @Test
    void newAndExistingMeFieldsAreReturnedWithSafeDefaults() throws Exception {
        mvc.perform(auth(get("/api/users/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(owner.getId()))
                .andExpect(jsonPath("$.email").value(owner.getEmail()))
                .andExpect(jsonPath("$.name").value(owner.getName()))
                .andExpect(jsonPath("$.avatarId").value("default"))
                .andExpect(jsonPath("$.introduction").value(""))
                .andExpect(jsonPath("$.completedErrandCount").value(0))
                .andExpect(jsonPath("$.communityPostCount").value(0))
                .andExpect(jsonPath("$.permissions.canManageUsers").value(false))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "star", "heart", "clover"})
    void eachSupportedAvatarCanBeSavedAndReadByAnotherMember(String avatar) throws Exception {
        mvc.perform(json(patch("/api/users/me"), "{\"avatarId\":\"" + avatar + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.avatarId").value(avatar))
                .andExpect(jsonPath("$.nickname").value(owner.getNickname()));
        mvc.perform(get(publicProfile(owner)).header("Authorization", bearer(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.avatarId").value(avatar));
        assertThat(users.findById(owner.getId()).orElseThrow().getAvatarId()).isEqualTo(avatar);
    }

    @Test
    void introductionOnlyCanBeSavedTrimmedAndExplicitlyCleared() throws Exception {
        mvc.perform(json(patch("/api/users/me"), """
                {"avatarId":"heart","introduction":"  안녕하세요!\\n심부름 도와드려요.  "}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.introduction").value("안녕하세요!\n심부름 도와드려요."));
        mvc.perform(json(patch("/api/users/me"), "{\"introduction\":\"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.introduction").value(""))
                .andExpect(jsonPath("$.avatarId").value("heart"));
        mvc.perform(get(publicProfile(owner)).header("Authorization", bearer(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.introduction").value(""));
    }

    @Test
    void omittedOrNullFieldsKeepValuesAndOldNameOnlyClientsRemainCompatible() throws Exception {
        mvc.perform(json(patch("/api/users/me"), "{\"avatarId\":\"star\",\"introduction\":\"소개\"}"))
                .andExpect(status().isOk());
        mvc.perform(json(patch("/api/users/me"), "{\"nickname\":\" 새 별명 \",\"avatarId\":null,\"introduction\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("새 별명"))
                .andExpect(jsonPath("$.avatarId").value("star"))
                .andExpect(jsonPath("$.introduction").value("소개"));
        mvc.perform(json(patch("/api/users/me"), "{\"name\":\" 새 이름 \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.avatarId").value("star"));
        for (String empty : List.of("{}", "{\"avatarId\":null,\"introduction\":null}")) {
            mvc.perform(json(patch("/api/users/me"), empty)).andExpect(status().isBadRequest());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "STAR", "star ", "../photo.jpg", "https://example.com/photo.png"})
    void unsupportedAvatarRejectsTheWholeUpdate(String invalid) throws Exception {
        mvc.perform(json(patch("/api/users/me"), "{\"nickname\":\"Should not save\",\"avatarId\":\"" + invalid + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(users.findById(owner.getId()).orElseThrow().getNickname()).isEqualTo(owner.getNickname());
    }

    @Test
    void introductionLengthBoundaryIsEnforcedWithoutPartialWrites() throws Exception {
        String boundary = "가".repeat(500);
        mvc.perform(json(patch("/api/users/me"), "{\"introduction\":\"" + boundary + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.introduction").value(boundary));
        mvc.perform(json(patch("/api/users/me"), "{\"nickname\":\"Should not save\",\"introduction\":\"" + boundary + "x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        User saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getNickname()).isEqualTo(owner.getNickname());
        assertThat(saved.getIntroduction()).isEqualTo(boundary);
    }

    @ParameterizedTest
    @EnumSource(UserGrade.class)
    void managementPermissionMatchesTheStoredGrade(UserGrade grade) throws Exception {
        User account = user(grade);
        mvc.perform(get("/api/users/me").header("Authorization", bearer(account)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.canManageUsers").value(grade == UserGrade.ADMIN));
        mvc.perform(get("/auth/admin/users/" + other.getEmail()).header("Authorization", bearer(account)))
                .andExpect(status().is(grade == UserGrade.ADMIN ? 200 : 403));
    }

    @Test
    void submittedIdsStatisticsAndPermissionsCannotChangeAnotherAccountOrEscalatePrivileges() throws Exception {
        mvc.perform(json(patch("/api/users/me"), """
                {"id":%s,"avatarId":"clover","introduction":"내 소개","grade":"ADMIN",
                 "pointBalance":99999,"completedErrandCount":999,"communityPostCount":999,
                 "permissions":{"canManageUsers":true},"email":"injected@example.com"}
                """.formatted(other.getId())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(owner.getId()))
                .andExpect(jsonPath("$.permissions.canManageUsers").value(false))
                .andExpect(jsonPath("$.pointBalance").value(0))
                .andExpect(jsonPath("$.completedErrandCount").value(0))
                .andExpect(jsonPath("$.communityPostCount").value(0));
        User saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getGrade()).isEqualTo(UserGrade.BRONZE);
        assertThat(saved.getEmail()).isEqualTo(owner.getEmail());
        assertThat(users.findById(other.getId()).orElseThrow().getAvatarId()).isEqualTo("default");
    }

    @Test
    void publicProfileUsesAWhitelistAndNeverExposesPrivateAccountFields() throws Exception {
        String response = mvc.perform(get(publicProfile(owner)).header("Authorization", bearer(other)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.nickname").value(owner.getNickname()))
                .andExpect(jsonPath("$.recruitingErrands.content").isEmpty())
                .andExpect(jsonPath("$.recruitingErrands.totalElements").value(0))
                .andExpect(jsonPath("$.recruitingErrands.totalPages").value(0))
                .andExpect(jsonPath("$.recruitingErrands.hasNext").value(false))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> fields = JsonPath.read(response, "$");
        assertThat(fields.keySet()).containsExactlyInAnyOrder("id", "nickname", "grade", "avatarId", "introduction",
                "pointBalance", "completedErrandCount", "communityPostCount", "recruitingErrands");
        assertThat(response).doesNotContain(owner.getEmail(), owner.getName(), owner.getPassword(), owner.getGoogleSubject());
    }

    @Test
    void allProfileReadsAndUpdatesRequireAuthentication() throws Exception {
        mvc.perform(get(publicProfile(owner))).andExpect(status().isUnauthorized());
        mvc.perform(get(publicProfile(owner)).header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/users/me").contentType(MediaType.APPLICATION_JSON).content("{\"avatarId\":\"star\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidTargetAndPaginationReturnDocumentedClientErrors() throws Exception {
        mvc.perform(auth(get("/api/users/9223372036854775807/profile")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
        for (String id : List.of("0", "-1", "not-a-number")) {
            mvc.perform(auth(get("/api/users/" + id + "/profile")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        for (String[] values : List.of(new String[]{"-1", "20"}, new String[]{"0", "0"},
                new String[]{"0", "101"}, new String[]{"invalid", "20"})) {
            mvc.perform(auth(get(publicProfile(owner))).param("page", values[0]).param("size", values[1]))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    @Test
    void activityCountsUseCompletedPerformerAndExistingCommunityPostsOnly() throws Exception {
        errand(other, owner, "COMPLETED", "완료 수행 1");
        errand(other, owner, "COMPLETED", "완료 수행 2");
        errand(owner, other, "COMPLETED", "내가 요청한 완료 건");
        errand(other, owner, "IN_PROGRESS", "진행 중 수행");
        errand(other, owner, "CANCELLED", "취소된 수행");
        errand(other, other, "COMPLETED", "다른 회원 완료 건");
        CommunityPost first = post(owner);
        post(owner);
        CommunityPost othersPost = post(other);
        jdbc.update("insert into comments(post_id,user_id,content,created_at) values(?,?,?,?)",
                othersPost.getId(), owner.getId(), "댓글은 글 수에 포함하지 않음", LocalDateTime.now());
        points.saveAllAndFlush(List.of(new PointTransaction(owner, 5000, "적립", LocalDateTime.now()),
                new PointTransaction(owner, -800, "사용", LocalDateTime.now()),
                new PointTransaction(other, 900000, "타인", LocalDateTime.now())));

        for (String path : List.of("/api/users/me", publicProfile(owner))) {
            mvc.perform(auth(get(path))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.pointBalance").value(4200))
                    .andExpect(jsonPath("$.completedErrandCount").value(2))
                    .andExpect(jsonPath("$.communityPostCount").value(2));
        }
        posts.delete(first);
        mvc.perform(auth(get(publicProfile(owner)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.communityPostCount").value(1));
    }

    @Test
    void publicProfileSupportsLargeBalancesWithoutUsingOnlyOneTransactionPage() throws Exception {
        for (int index = 0; index < 30; index++) {
            points.save(new PointTransaction(owner, 100, "적립", LocalDateTime.now()));
        }
        points.saveAndFlush(new PointTransaction(owner, 3_000_000_000L, "큰 적립", LocalDateTime.now()));
        mvc.perform(auth(get(publicProfile(owner)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pointBalance").value(3_000_003_000L));
    }

    @Test
    void recruitingErrandsAreOwnedMatchingOnlyAndPaginatedWithStableOrdering() throws Exception {
        Errand oldest = errand(owner, null, "MATCHING", "모집 1");
        Errand middle = errand(owner, null, "MATCHING", "모집 2");
        Errand newest = errand(owner, null, "MATCHING", "모집 3");
        LocalDateTime sameTime = LocalDateTime.of(2026, 11, 1, 12, 0);
        for (Errand e : List.of(oldest, middle, newest)) {
            jdbc.update("update errands set created_at = ? where id = ?", sameTime, e.getId());
        }
        errand(owner, other, "IN_PROGRESS", "진행 중");
        errand(owner, other, "COMPLETED", "완료");
        errand(owner, null, "CANCELLED", "취소");
        errand(other, owner, "MATCHING", "다른 회원이 작성");
        mvc.perform(auth(get(publicProfile(owner))).param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recruitingErrands.content[0].id").value(newest.getId()))
                .andExpect(jsonPath("$.recruitingErrands.content[1].id").value(middle.getId()))
                .andExpect(jsonPath("$.recruitingErrands.totalElements").value(3))
                .andExpect(jsonPath("$.recruitingErrands.totalPages").value(2))
                .andExpect(jsonPath("$.recruitingErrands.hasNext").value(true))
                .andExpect(jsonPath("$.completedErrandCount").value(0));
        mvc.perform(auth(get(publicProfile(owner))).param("page", "1").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recruitingErrands.content.length()").value(1))
                .andExpect(jsonPath("$.recruitingErrands.content[0].id").value(oldest.getId()))
                .andExpect(jsonPath("$.recruitingErrands.hasNext").value(false));
        mvc.perform(auth(get(publicProfile(owner))).param("page", "9").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recruitingErrands.content").isEmpty())
                .andExpect(jsonPath("$.recruitingErrands.totalElements").value(3));
    }

    @Test
    void separateConcurrentProfileChangesDoNotOverwriteEachOther() throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var avatar = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return profiles.updateProfile(owner.getId(), new UpdateRequest(null, null, "heart", null));
            });
            var introduction = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return profiles.updateProfile(owner.getId(), new UpdateRequest(null, null, null, "소개"));
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            avatar.get(10, TimeUnit.SECONDS);
            introduction.get(10, TimeUnit.SECONDS);
        }
        User saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getAvatarId()).isEqualTo("heart");
        assertThat(saved.getIntroduction()).isEqualTo("소개");
    }

    @Test
    void profileChangesKeepExistingLoginSessionsAndCredentials() throws Exception {
        var session = sessions.issue(owner);
        mvc.perform(patch("/api/users/me").header("Authorization", "Bearer " + session.accessToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"introduction\":\"수정\"}"))
                .andExpect(status().isOk());
        assertThat(sessions.refresh(session.refreshToken()).accessToken()).isNotBlank();
        User saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getPassword()).isEqualTo(owner.getPassword());
        assertThat(saved.getSecurityVersion()).isEqualTo(owner.getSecurityVersion());
    }

    @Test
    void publicRouteDoesNotAllowModifyingTheTargetUser() throws Exception {
        mvc.perform(json(patch(publicProfile(other)), "{\"introduction\":\"injected\"}"))
                .andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        assertThat(users.findById(other.getId()).orElseThrow().getIntroduction()).isEmpty();
    }

    @Test
    void openApiContainsTheContractAndOnlyPublicResponseFields() throws Exception {
        String spec = mvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/users/{userId}/profile'].get.responses['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/PublicUserProfileResponse"))
                .andExpect(jsonPath("$.paths['/api/users/{userId}/profile'].get.responses['401'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.components.schemas.UserProfileUpdateRequest.properties.introduction.maxLength").value(500))
                .andExpect(jsonPath("$.components.schemas.UserProfileUpdateRequest.properties.avatarId.enum")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("default", "star", "heart", "clover")))
                .andExpect(jsonPath("$.components.schemas.UserProfileResponse.properties.permissions").exists())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> publicFields = JsonPath.read(spec, "$.components.schemas.PublicUserProfileResponse.properties");
        assertThat(publicFields.keySet()).containsExactlyInAnyOrder("id", "nickname", "grade", "avatarId", "introduction",
                "pointBalance", "completedErrandCount", "communityPostCount", "recruitingErrands");
        Path output = Path.of("build", "api-docs", "haazy-user-profiles.json");
        Files.createDirectories(output.getParent());
        Files.writeString(output, spec);
    }

    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .name("private-name-" + UUID.randomUUID()).nickname("회원")
                .password("private-test-hash").googleSubject(UUID.randomUUID().toString()).grade(grade).build());
    }

    private Errand errand(User requester, User performer, String status, String title) {
        Errand e = errands.saveAndFlush(new Errand(requester.getId(), 1L, title, "공개 내용", 100));
        jdbc.update("update errands set performer_id = ?, status = ? where id = ?",
                performer == null ? null : performer.getId(), status, e.getId());
        return e;
    }

    private CommunityPost post(User author) {
        return posts.saveAndFlush(CommunityPost.builder().authorId(author.getId()).categoryId(1L)
                .title("커뮤니티 글").content("내용").build());
    }

    private String bearer(User user) { return "Bearer " + jwt.createAccessToken(user); }
    private String publicProfile(User user) { return "/api/users/" + user.getId() + "/profile"; }
    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request) { return request.header("Authorization", token); }
    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return auth(request).contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
