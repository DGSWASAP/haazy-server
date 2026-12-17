package com.haazy.org.backend.errand;

import com.haazy.org.backend.category.repository.CategoryRepository;
import com.haazy.org.backend.errand.controller.ErrandController;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.errand.service.ErrandService;
import com.haazy.org.backend.errand.service.ErrandPhotoViews;
import com.haazy.org.backend.errand.repository.ErrandPhotoRepository;
import com.haazy.org.backend.point.service.ErrandPointHoldService;
import com.haazy.org.backend.exception.GlobalExceptionHandler;
import com.haazy.org.backend.security.JwtPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ErrandApiTest {
    private MockMvc mvc;
    private ErrandRepository repository;
    private CategoryRepository categories;
    private Errand errand;
    private ErrandPointHoldService pointHolds;

    @org.junit.jupiter.api.AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        repository = mock(ErrandRepository.class);
        categories = mock(CategoryRepository.class);
        pointHolds = mock(ErrandPointHoldService.class);
        mvc = MockMvcBuilders.standaloneSetup(new ErrandController(new ErrandService(repository, categories,
                        pointHolds, new ErrandPhotoViews(mock(ErrandPhotoRepository.class), org.mockito.Mockito.mock(com.haazy.org.backend.user.repository.UserRepository.class)))))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
        SecurityContextHolder.clearContext();
        errand = new Errand(10L, 1L, "편의점 심부름", "물을 사다 주세요", 2000);
        ReflectionTestUtils.setField(errand, "id", 1L);
        when(repository.findById(1L)).thenReturn(Optional.of(errand));
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(errand));
        when(categories.existsById(1L)).thenReturn(true);
        when(repository.save(any(Errand.class))).thenAnswer(invocation -> {
            Errand saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 2L);
            return saved;
        });
    }

    private void login(Long userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new JwtPrincipal(userId, "test@example.com", "USER"), null, List.of()));
    }

    private String body(String title) {
        return "{\"categoryId\":1,\"title\":\"" + title + "\",\"content\":\"물을 사다 주세요\",\"price\":2000}";
    }

    @Test
    void invalidPaginationReturns400ForListAndMyList() throws Exception {
        login(10L);
        for (String path : List.of("/api/errands", "/api/errands/me")) {
            for (String[] query : List.of(new String[]{"page", "-1"}, new String[]{"page", "abc"},
                    new String[]{"size", "0"}, new String[]{"size", "101"}, new String[]{"size", "abc"})) {
                mvc.perform(get(path).param(query[0], query[1])).andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            }
        }
        verifyNoInteractions(repository);
    }

    @Test
    void titleOf101CharactersReturns400OnCreateAndUpdate() throws Exception {
        login(10L);
        mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON).content(body("가".repeat(101))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(body("가".repeat(101))))
                .andExpect(status().isBadRequest());
        verify(repository, never()).save(any());
    }

    @Test
    void titleOf100CharactersCreatesSuccessfullyUsingJwtOwner() throws Exception {
        login(10L);
        mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON).content(body("가".repeat(100))))
                .andExpect(status().isCreated()).andExpect(content().string("2"));
        verify(repository).save(argThat(e -> e.getRequesterId().equals(10L)));
    }

    @Test
    void searchAndMyListStillReturnPages() throws Exception {
        login(10L);
        when(repository.searchByCategoryIdAndKeyword(eq(1L), eq("편의점"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(errand), org.springframework.data.domain.PageRequest.of(0, 20), 1));
        when(repository.findByRequesterId(eq(10L), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(errand), org.springframework.data.domain.PageRequest.of(0, 20), 1));
        mvc.perform(get("/api/errands").param("keyword", " 편의점 ").param("categoryId", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.number").value(0)).andExpect(jsonPath("$.last").value(true));
        mvc.perform(get("/api/errands/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].requesterId").value(10));
    }

    @Test
    void ownerCanUpdateAndDelete() throws Exception {
        login(10L);
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(body("수정 제목")))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/errands/1")).andExpect(status().isNoContent());
        verify(repository).delete(errand);
    }

    @Test
    void updatePreservesContentWhenOmittedOrNullAndReplacesItWhenProvided() throws Exception {
        login(10L);
        for (String requestBody : List.of(
                """
                {"categoryId":1,"title":"수정 제목","price":3000}
                """,
                """
                {"categoryId":1,"title":"수정 제목","content":null,"price":3000}
                """)) {
            mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(requestBody))
                    .andExpect(status().isNoContent());
            mvc.perform(get("/api/errands/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title").value("수정 제목"))
                    .andExpect(jsonPath("$.content").value("물을 사다 주세요"));
        }

        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content("""
                {"categoryId":1,"title":"수정 제목","content":"새 상세 설명","price":3000}
                """))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/errands/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("새 상세 설명"));
    }

    @Test
    void otherUserCannotUpdateOrDelete() throws Exception {
        login(20L);
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(body("수정 제목")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ERRAND_ACCESS_DENIED"));
        mvc.perform(delete("/api/errands/1")).andExpect(status().isForbidden());
        verify(repository, never()).delete(any());
    }

    @Test
    void missingErrandAndCategoryReturn404() throws Exception {
        login(10L);
        mvc.perform(get("/api/errands/999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ERRAND_NOT_FOUND"));
        when(categories.existsById(1L)).thenReturn(false);
        mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON).content(body("제목")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
    }

    @Test
    void matchedErrandCannotBeUpdatedOrDeleted() throws Exception {
        login(10L);
        ReflectionTestUtils.setField(errand, "status", "IN_PROGRESS");
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(body("수정 제목")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ERRAND_NOT_EDITABLE"));
        mvc.perform(delete("/api/errands/1")).andExpect(status().isBadRequest());
    }

    @Test
    void invalidNumericValuesReturn400OnCreateAndUpdateBeforeRepositoryAccess() throws Exception {
        login(10L);
        for (String value : List.of("2000.9", "-0.9", "2000.0", "2e3", "\"2000\"", "true", "2147483648", "null")) {
            String json = body("보상금 검증").replace("2000", value);
            mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        for (String value : List.of("1.9", "1.0", "1e0", "\"1\"", "true", "9223372036854775808", "null")) {
            String json = body("카테고리 검증").replace("\"categoryId\":1", "\"categoryId\":" + value);
            mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        verifyNoInteractions(repository, categories);
    }

    @Test
    void zeroAndMaximumIntegerPricesRemainValid() throws Exception {
        login(10L);
        for (String value : List.of("0", "2147483647")) {
            mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON)
                    .content(body("정수 보상금").replace("2000", value)))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void priceOnlyPatchPreservesTheExistingTextAndCategoryAndAdjustsPoints() throws Exception {
        login(10L);
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content("{\"price\":3000}"))
                .andExpect(status().isNoContent());

        assertThat(errand.getContent()).isEqualTo("물을 사다 주세요");
        assertThat(errand.getTitle()).isEqualTo("편의점 심부름");
        assertThat(errand.getCategoryId()).isEqualTo(1L);
        assertThat(errand.getPrice()).isEqualTo(3000);
        verify(pointHolds).adjust(1L, 3000);
        verifyNoInteractions(categories);
    }

    @Test
    void omittingContentPreservesItEvenWithThePreviousFullPatchFormat() throws Exception {
        login(10L);
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":1,\"title\":\"새 제목\",\"price\":2000}"))
                .andExpect(status().isNoContent());
        assertThat(errand.getContent()).isEqualTo("물을 사다 주세요");
    }

    @Test
    void nullKeepsContentAndOnlyEmptyStringClearsItWithoutChangingReservedPoints() throws Exception {
        login(10L);
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content("{\"content\":null}"))
                .andExpect(status().isNoContent());
        assertThat(errand.getContent()).isEqualTo("물을 사다 주세요");
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"\"}"))
                .andExpect(status().isNoContent());
        assertThat(errand.getContent()).isEmpty();
        assertThat(errand.getPrice()).isEqualTo(2000);
        verifyNoInteractions(pointHolds);
    }

    @Test
    void patchRejectsBlankOrNullTitleAndCreateStillRequiresItsFields() throws Exception {
        login(10L);
        for (String json : List.of("{\"title\":\"\"}", "{\"title\":\"   \"}", "{\"title\":null}")) {
            mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest());
        }
        for (String json : List.of("{}", "{\"price\":100}", "{\"categoryId\":1,\"price\":100}")) {
            mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(repository, categories, pointHolds);
    }

    @Test
    void patchCannotSpoofTheContentPresenceFlagToEraseOmittedContent() throws Exception {
        login(10L);
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"새 제목\",\"contentPresent\":true}"))
                .andExpect(status().isNoContent());
        assertThat(errand.getContent()).isEqualTo("물을 사다 주세요");
        verifyNoInteractions(pointHolds);
    }

    @Test
    void oversizedContentIsRejectedOnCreateAndPatch() throws Exception {
        login(10L);
        String oversized = body("제목").replace("물을 사다 주세요", "가".repeat(10_001));
        mvc.perform(post("/api/errands").contentType(MediaType.APPLICATION_JSON).content(oversized))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/errands/1").contentType(MediaType.APPLICATION_JSON).content(oversized))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(repository, categories, pointHolds);
    }
}
