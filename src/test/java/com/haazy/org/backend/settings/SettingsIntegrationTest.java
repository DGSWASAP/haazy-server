package com.haazy.org.backend.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.notification.entity.PushTypes.Category;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.settings.dto.SettingsDto.InquiryRequest;
import com.haazy.org.backend.settings.entity.SupportInquiry;
import com.haazy.org.backend.settings.repository.*;
import com.haazy.org.backend.settings.service.*;
import com.haazy.org.backend.user.entity.*;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:settings-info;MODE=MariaDB;DB_CLOSE_DELAY=-1",
      "app.info.terms-url=https://school.example.test/terms",
      "app.info.terms-version=",
      "app.info.notices-url=https://school.example.test/notices"
    })
@AutoConfigureMockMvc
class SettingsIntegrationTest {
  private static final String MINE = "/api/users/me/inquiries";
  private static final String PREFS = "/api/users/me/notification-settings";
  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired JwtProvider jwt;
  @Autowired SupportInquiryRepository inquiries;
  @Autowired NotificationPreferenceRepository preferences;
  @Autowired NotificationPreferenceService notificationService;
  @Autowired SupportInquiryService inquiryService;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

  User owner, other, admin;

  @BeforeEach
  void seed() {
    owner = user(UserGrade.BRONZE);
    other = user(UserGrade.BRONZE);
    admin = user(UserGrade.ADMIN);
  }

  @Test
  void publicLinksExposeOnlyPublicConfiguredAndUnconfiguredGuides() throws Exception {
    mvc.perform(get("/api/info/public"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.terms.status").value("CONFIGURED"))
        .andExpect(jsonPath("$.terms.url").value("https://school.example.test/terms"))
        .andExpect(jsonPath("$.termsVersion").isEmpty())
        .andExpect(jsonPath("$.privacy.status").value("UNCONFIGURED"))
        .andExpect(jsonPath("$.privacy.url").isEmpty())
        .andExpect(jsonPath("$.notices").doesNotExist());
    mvc.perform(get("/api/info/member")).andExpect(status().isUnauthorized());
    mvc.perform(auth(get("/api/info/member"), owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.notices.url").value("https://school.example.test/notices"));
  }

  @Test
  void privateRoutesRequireAuthentication() throws Exception {
    mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
    mvc.perform(
            post(MINE)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), "제목", "내용")))
        .andExpect(status().isUnauthorized());
    mvc.perform(get(PREFS)).andExpect(status().isUnauthorized());
    mvc.perform(
            patch(PREFS).contentType(MediaType.APPLICATION_JSON).content("{\"chatEnabled\":false}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/inquiries")).andExpect(status().isUnauthorized());
  }

  @Test
  void savesExactlyOneReceiptForRetriesAndRejectsChangedContent() throws Exception {
    UUID request = UUID.randomUUID();
    String id =
        mvc.perform(json(post(MINE), owner, body(request, " 제목 ", " 내용 ")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").isNumber())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String retried =
        mvc.perform(json(post(MINE), owner, body(request, "제목", "내용")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(retried).isEqualTo(id);
    assertThat(inquiries.findByUserIdAndRequestId(owner.getId(), request.toString())).isPresent();
    mvc.perform(json(post(MINE), owner, body(request, "다른 제목", "내용")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INQUIRY_REQUEST_CONFLICT"));
    mvc.perform(json(post(MINE), other, body(request, "다른 회원 제목", "내용")))
        .andExpect(status().isOk());
  }

  @Test
  void concurrentRetriesCreateOneDatabaseRow() throws Exception {
    UUID request = UUID.randomUUID();
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<Long> task =
          () -> {
            assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
            return inquiryService
                .create(owner.getId(), new InquiryRequest(request, "동시 접수", "본문"))
                .id();
          };
      var first = pool.submit(task);
      var second = pool.submit(task);
      start.countDown();
      assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
    }
    assertThat(
            inquiries.findByUserId(
                owner.getId(), org.springframework.data.domain.Pageable.unpaged()))
        .hasSize(1);
  }

  @Test
  void limitsNewInquiriesButAllowsSameRequestRetryAtLimit() throws Exception {
    UUID first = UUID.randomUUID();
    for (int i = 0; i < 5; i++) {
      mvc.perform(json(post(MINE), owner, body(i == 0 ? first : UUID.randomUUID(), "문의", "본문")))
          .andExpect(status().isOk());
    }
    mvc.perform(json(post(MINE), owner, body(UUID.randomUUID(), "문의", "본문")))
        .andExpect(status().isTooManyRequests());
    mvc.perform(json(post(MINE), owner, body(first, "문의", "본문"))).andExpect(status().isOk());
    mvc.perform(json(post(MINE), other, body(UUID.randomUUID(), "문의", "본문")))
        .andExpect(status().isOk());
  }

  @Test
  void validatesInquiryAndPaginationInputs() throws Exception {
    for (String title : List.of(" ", "가".repeat(101))) {
      mvc.perform(json(post(MINE), owner, body(UUID.randomUUID(), title, "본문")))
          .andExpect(status().isBadRequest());
    }
    for (String content : List.of(" ", "가".repeat(5001))) {
      mvc.perform(json(post(MINE), owner, body(UUID.randomUUID(), "제목", content)))
          .andExpect(status().isBadRequest());
    }
    mvc.perform(json(post(MINE), owner, "{\"title\":\"제목\",\"content\":\"본문\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(json(post(MINE), owner, "{\"requestId\":\"bad\"}"))
        .andExpect(status().isBadRequest());
    for (String query : List.of("?page=-1", "?page=abc", "?size=0", "?size=101")) {
      mvc.perform(auth(get(MINE + query), owner)).andExpect(status().isBadRequest());
      mvc.perform(auth(get("/api/admin/inquiries" + query), admin))
          .andExpect(status().isBadRequest());
    }
  }

  @Test
  void ownAdminAndOtherAccessAndProcessingAreSeparated() throws Exception {
    var row =
        inquiries.saveAndFlush(new SupportInquiry(owner.getId(), UUID.randomUUID(), "문의", "내용"));
    mvc.perform(auth(get(MINE + "/" + row.getId()), owner)).andExpect(status().isOk());
    mvc.perform(auth(get(MINE + "/" + row.getId()), other)).andExpect(status().isNotFound());
    mvc.perform(auth(get("/api/admin/inquiries"), owner)).andExpect(status().isForbidden());
    mvc.perform(
            json(patch("/api/admin/inquiries/" + row.getId()), other, "{\"status\":\"CLOSED\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(auth(get("/api/admin/inquiries/" + row.getId()), admin)).andExpect(status().isOk());
    mvc.perform(
            json(
                patch("/api/admin/inquiries/" + row.getId()),
                admin,
                "{\"status\":\"ANSWERED\",\"answer\":\" 확인했습니다. \"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.answer").value("확인했습니다."));
    mvc.perform(auth(get(MINE + "/" + row.getId()), owner))
        .andExpect(jsonPath("$.status").value("ANSWERED"));
    assertThat(inquiries.findById(row.getId()).orElseThrow().getProcessedBy())
        .isEqualTo(admin.getId());
    mvc.perform(
            json(patch("/api/admin/inquiries/" + row.getId()), admin, "{\"status\":\"ANSWERED\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            json(patch("/api/admin/inquiries/" + row.getId()), admin, "{\"status\":\"CLOSED\"}"))
        .andExpect(status().isOk());
    mvc.perform(auth(get(MINE + "/99999999"), owner)).andExpect(status().isNotFound());
  }

  @Test
  void concurrentPreferencePatchesPreserveIndependentChoices() throws Exception {
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var chat =
          pool.submit(
              () -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return notificationService.update(
                    owner.getId(),
                    new com.haazy.org.backend.settings.dto.SettingsDto.PreferencePatch(
                        null, false, null));
              });
      var errand =
          pool.submit(
              () -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return notificationService.update(
                    owner.getId(),
                    new com.haazy.org.backend.settings.dto.SettingsDto.PreferencePatch(
                        null, null, false));
              });
      start.countDown();
      chat.get(10, TimeUnit.SECONDS);
      errand.get(10, TimeUnit.SECONDS);
    }
    var saved = notificationService.get(owner.getId());
    assertThat(saved.pushEnabled()).isTrue();
    assertThat(saved.chatEnabled()).isFalse();
    assertThat(saved.errandEnabled()).isFalse();
  }

  @Test
  void swaggerExposesSettingsContracts() throws Exception {
    mvc.perform(auth(get("/v3/api-docs"), admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/info/public'].get").exists())
        .andExpect(jsonPath("$.paths['/api/users/me/inquiries'].post.responses['409']").exists())
        .andExpect(jsonPath("$.paths['/api/users/me/notification-settings'].patch").exists())
        .andExpect(
            jsonPath("$.paths['/api/admin/inquiries/{id}'].patch.responses['403']").exists());
  }

  @Test
  void emptyPagesAndDeterministicOrdering() throws Exception {
    mvc.perform(auth(get(MINE), owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isEmpty())
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.totalPages").value(0))
        .andExpect(jsonPath("$.totalElements").value(0));
    var first =
        inquiries.saveAndFlush(new SupportInquiry(owner.getId(), UUID.randomUUID(), "첫 문의", "내용"));
    var second =
        inquiries.saveAndFlush(new SupportInquiry(owner.getId(), UUID.randomUUID(), "둘째 문의", "내용"));
    jdbc.update(
        "update support_inquiries set created_at=? where user_id=?",
        LocalDateTime.of(2026, 1, 1, 0, 0),
        owner.getId());
    mvc.perform(auth(get(MINE).param("size", "1").param("sort", "id,asc"), owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(second.getId()))
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.hasNext").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.last").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.totalPages").value(2));
    mvc.perform(auth(get(MINE).param("page", "1").param("size", "1"), owner))
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.content[0].id").value(first.getId()));
    mvc.perform(auth(get(MINE).param("page", "99"), owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isEmpty());
    mvc.perform(auth(get(MINE), other)).andExpect(jsonPath("$.content").isEmpty());
    mvc.perform(auth(get("/api/admin/inquiries"), admin)).andExpect(status().isOk());
  }

  @Test
  void notificationDefaultsPersistAndPatchesKeepOtherChoices() throws Exception {
    mvc.perform(auth(get(PREFS), owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pushEnabled").value(true))
        .andExpect(jsonPath("$.chatEnabled").value(true))
        .andExpect(jsonPath("$.errandEnabled").value(true));
    assertThat(preferences.findById(owner.getId())).isPresent();
    mvc.perform(
            json(
                patch(PREFS + "?userId=" + other.getId()),
                owner,
                "{\"chatEnabled\":false,\"errandEnabled\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.chatEnabled").value(false))
        .andExpect(jsonPath("$.errandEnabled").value(true));
    assertThat(preferences.findById(other.getId())).isEmpty();
    mvc.perform(json(patch(PREFS), owner, "{\"pushEnabled\":false}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.chatEnabled").value(false));
    mvc.perform(auth(get(PREFS), owner)).andExpect(jsonPath("$.pushEnabled").value(false));
    assertThat(
            jdbc.queryForObject(
                "select push_enabled from notification_preferences where user_id = ?",
                Boolean.class,
                owner.getId()))
        .isFalse();
    assertThat(notificationService.allowsPush(owner.getId(), Category.ERRAND)).isFalse();
    mvc.perform(json(patch(PREFS), owner, "{\"pushEnabled\":true}")).andExpect(status().isOk());
    assertThat(notificationService.allowsPush(owner.getId(), Category.CHAT)).isFalse();
    assertThat(notificationService.allowsPush(owner.getId(), Category.ERRAND)).isTrue();
    assertThat(notificationService.allowsPush(other.getId(), Category.CHAT)).isTrue();
    assertThat(notificationService.allowsPush(Long.MAX_VALUE, Category.CHAT)).isFalse();
    mvc.perform(json(patch(PREFS), owner, "{}")).andExpect(status().isBadRequest());
    mvc.perform(json(patch("/api/users/" + other.getId() + "/notification-settings"), owner, "{}"))
        .andExpect(status().isNotFound());
  }

  private User user(UserGrade grade) {
    return users.saveAndFlush(
        User.builder()
            .email(UUID.randomUUID() + "@example.com")
            .password("test-placeholder")
            .name("테스트")
            .nickname("테스트")
            .grade(grade)
            .build());
  }

  private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder r, User user) {
    return r.header("Authorization", "Bearer " + jwt.createAccessToken(user));
  }

  private MockHttpServletRequestBuilder json(
      MockHttpServletRequestBuilder r, User user, String body) {
    return auth(r, user).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private String body(UUID id, String title, String content) {
    return "{\"requestId\":\""
        + id
        + "\",\"title\":\""
        + title
        + "\",\"content\":\""
        + content
        + "\"}";
  }
}
