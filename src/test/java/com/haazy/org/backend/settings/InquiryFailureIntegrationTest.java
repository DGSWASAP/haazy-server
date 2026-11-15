package com.haazy.org.backend.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.settings.repository.SupportInquiryRepository;
import com.haazy.org.backend.user.entity.*;
import com.haazy.org.backend.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = "spring.datasource.url=jdbc:h2:mem:inquiry-failure;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class InquiryFailureIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired jakarta.persistence.EntityManager entityManager;
  @Autowired UserRepository users;
  @Autowired JwtProvider jwt;
  @MockitoSpyBean SupportInquiryRepository inquiries;

  @Test
  void commitFailureAfterInsertReturnsNoReceiptAndRollsBack() throws Exception {
    var user =
        users.saveAndFlush(
            User.builder()
                .email(UUID.randomUUID() + "@example.com")
                .password("test-placeholder")
                .name("테스트")
                .nickname("테스트")
                .grade(UserGrade.BRONZE)
                .build());
    UUID request = UUID.randomUUID();
    doAnswer(
            invocation -> {
              var inquiry = invocation.getArgument(0);
              entityManager.persist(inquiry);
              entityManager.flush();
              org.springframework.transaction.support.TransactionSynchronizationManager
                  .registerSynchronization(
                      new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void beforeCommit(boolean readOnly) {
                          throw new org.springframework.dao.DataAccessResourceFailureException(
                              "simulated commit failure");
                        }
                      });
              return inquiry;
            })
        .when(inquiries)
        .saveAndFlush(any());
    try {
      mvc.perform(
              post("/api/users/me/inquiries")
                  .header("Authorization", "Bearer " + jwt.createAccessToken(user))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      "{\"requestId\":\"" + request + "\",\"title\":\"문의\",\"content\":\"내용\"}"))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.id").doesNotExist());
      assertThat(inquiries.findByUserIdAndRequestId(user.getId(), request.toString())).isEmpty();
    } finally {
      reset(inquiries);
    }
  }

  @Test
  void databaseFailureReturnsNoReceiptOrSuccess() throws Exception {
    var user =
        users.saveAndFlush(
            User.builder()
                .email(UUID.randomUUID() + "@example.com")
                .password("test-placeholder")
                .name("테스트")
                .nickname("테스트")
                .grade(UserGrade.BRONZE)
                .build());
    UUID request = UUID.randomUUID();
    doThrow(
            new org.springframework.dao.DataAccessResourceFailureException(
                "simulated database failure"))
        .when(inquiries)
        .saveAndFlush(any());
    try {
      mvc.perform(
              post("/api/users/me/inquiries")
                  .header("Authorization", "Bearer " + jwt.createAccessToken(user))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      "{\"requestId\":\"" + request + "\",\"title\":\"문의\",\"content\":\"내용\"}"))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
          .andExpect(jsonPath("$.id").doesNotExist());
      assertThat(inquiries.findByUserIdAndRequestId(user.getId(), request.toString())).isEmpty();
    } finally {
      reset(inquiries);
    }
  }
}
