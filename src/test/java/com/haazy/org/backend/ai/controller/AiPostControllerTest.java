package com.haazy.org.backend.ai.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.AiPostDraftService;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MultipartFile;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai-post-controller;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "app.ai.api-key="
})
@AutoConfigureMockMvc
class AiPostControllerTest {

    private static final String ENDPOINT = "/api/ai/post-drafts";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;

    // A real authenticated request reaches the controller, but never an AI provider.
    @MockitoBean AiPostDraftService drafts;

    private User owner;
    private String authorization;
    private MockMultipartFile image;

    @BeforeEach
    void seed() {
        owner = users.saveAndFlush(User.builder()
                .email(UUID.randomUUID() + "@dgsw.hs.kr")
                .password("unused-test-password-hash")
                .name("사진 작성자")
                .nickname("사진 작성자")
                .grade(UserGrade.BRONZE)
                .build());
        authorization = "Bearer " + jwt.createAccessToken(owner);
        image = new MockMultipartFile("image", "photo.jpg", MediaType.IMAGE_JPEG_VALUE,
                "test image bytes".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void requiresAuthenticationBeforeCallingDraftService() throws Exception {
        mvc.perform(multipart(ENDPOINT).file(image))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verifyNoInteractions(drafts);
    }

    @Test
    void rejectsMalformedBearerToken() throws Exception {
        mvc.perform(multipart(ENDPOINT).file(image)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(drafts);
    }

    @Test
    void rejectsTokenForDeletedUser() throws Exception {
        users.deleteById(owner.getId());

        mvc.perform(multipart(ENDPOINT).file(image)
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(drafts);
    }

    @Test
    void returnsEditableDraftForAuthenticatedUserAndDisablesCaching() throws Exception {
        when(drafts.generate(eq(owner.getId()), any(MultipartFile.class),
                eq(PostType.LOST), eq("검은색 지갑을 찾고 있어요.")))
                .thenReturn(new DraftResponse("검은색 지갑을 찾습니다", "사진과 같은 지갑을 찾고 있습니다."));

        mvc.perform(multipart(ENDPOINT).file(image)
                        .param("postType", "LOST")
                        .param("context", "검은색 지갑을 찾고 있어요.")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.title").value("검은색 지갑을 찾습니다"))
                .andExpect(jsonPath("$.content").value("사진과 같은 지갑을 찾고 있습니다."));

        verify(drafts).generate(owner.getId(), image, PostType.LOST, "검은색 지갑을 찾고 있어요.");
    }

    @Test
    void usesCommunityAndEmptyContextWhenOptionalFieldsAreOmitted() throws Exception {
        when(drafts.generate(eq(owner.getId()), any(MultipartFile.class),
                eq(PostType.COMMUNITY), eq("")))
                .thenReturn(new DraftResponse("함께 나눠요", "사진에 담긴 이야기를 나눕니다."));

        mvc.perform(multipart(ENDPOINT).file(image)
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("함께 나눠요"));

        verify(drafts).generate(owner.getId(), image, PostType.COMMUNITY, "");
    }

    @Test
    void missingImageIsBadRequestAndDoesNotCallProvider() throws Exception {
        mvc.perform(multipart(ENDPOINT)
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(drafts);
    }

    @Test
    void unknownPostTypeIsBadRequestAndDoesNotCallProvider() throws Exception {
        mvc.perform(multipart(ENDPOINT).file(image)
                        .param("postType", "UNKNOWN")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(drafts);
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {
            "AI_IMAGE_TOO_LARGE", "AI_INVALID_IMAGE", "AI_UNAVAILABLE",
            "AI_RATE_LIMITED", "AI_PROVIDER_RATE_LIMITED", "AI_TIMEOUT", "AI_INVALID_RESPONSE",
            "AI_RESPONSE_INCOMPLETE"
    })
    void mapsKnownAiFailuresToPublicErrorContract(ErrorCode error) throws Exception {
        when(drafts.generate(eq(owner.getId()), any(MultipartFile.class),
                eq(PostType.COMMUNITY), eq("")))
                .thenThrow(new BusinessException(error));

        mvc.perform(multipart(ENDPOINT).file(image)
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().is(error.getStatus().value()))
                .andExpect(jsonPath("$.status").value(error.getStatus().value()))
                .andExpect(jsonPath("$.code").value(error.getCode()))
                .andExpect(jsonPath("$.message").value(error.getMessage()))
                .andExpect(jsonPath("$.path").value(ENDPOINT));
    }

    @Test
    void openApiDocumentsMultipartUploadAndBearerAuthentication() throws Exception {
        mvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/ai/post-drafts'].post.requestBody"
                        + ".content['multipart/form-data'].schema").exists())
                .andExpect(jsonPath("$.paths['/api/ai/post-drafts'].post.security[*].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/api/ai/post-drafts'].post.responses['200']").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));

        verifyNoInteractions(drafts);
    }
}
