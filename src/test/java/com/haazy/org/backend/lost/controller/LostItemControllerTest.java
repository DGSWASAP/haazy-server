package com.haazy.org.backend.lost.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.exception.GlobalExceptionHandler;
import com.haazy.org.backend.lost.dto.LostItemDto.CreateRequest;
import com.haazy.org.backend.lost.dto.LostItemDto.CategoryResponse;
import com.haazy.org.backend.lost.dto.LostItemDto.Response;
import com.haazy.org.backend.lost.dto.LostItemDto.UpdateRequest;
import com.haazy.org.backend.lost.entity.LostItemStatus;
import com.haazy.org.backend.lost.entity.LostItemType;
import com.haazy.org.backend.lost.service.LostItemService;
import com.haazy.org.backend.security.JwtPrincipal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class LostItemControllerTest {

    private final LostItemService service = mock(LostItemService.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        JwtPrincipal principal = new JwtPrincipal(7L, "author@example.com", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null));
        mockMvc = MockMvcBuilders.standaloneSetup(new LostItemController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createsItemForAuthenticatedUser() throws Exception {
        when(service.create(org.mockito.ArgumentMatchers.eq(7L), any(CreateRequest.class)))
                .thenReturn(response());

        mockMvc.perform(post("/lost/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type":"LOST",
                                  "categoryId":1,
                                  "title":"검은색 지갑",
                                  "content":"학생증이 들어 있습니다.",
                                  "location":"본관 1층",
                                  "occurredDate":"2026-10-13",
                                  "occurredTime":"15:30:00"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.authorId").value(7))
                .andExpect(jsonPath("$.status").value("SEARCHING"));
    }

    @Test
    void rejectsMissingRequiredFields() throws Exception {
        mockMvc.perform(post("/lost/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"LOST\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsFutureOccurredDate() throws Exception {
        mockMvc.perform(post("/lost/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type":"LOST",
                                  "categoryId":1,
                                  "title":"지갑",
                                  "content":"내용",
                                  "location":"본관",
                                  "occurredDate":"2999-01-01"
                                }
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void returnsItemList() throws Exception {
        when(service.findAll(0, 20)).thenReturn(List.of(response()));

        mockMvc.perform(get("/lost/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10));
    }

    @Test
    void returnsLostCategories() throws Exception {
        when(service.findCategories()).thenReturn(List.of(new CategoryResponse(9L, "전자기기")));

        mockMvc.perform(get("/lost/items/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(9))
                .andExpect(jsonPath("$[0].name").value("전자기기"));
    }

    @Test
    void updatesItemWithAuthenticatedAuthor() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(10L), org.mockito.ArgumentMatchers.eq(7L),
                any(UpdateRequest.class))).thenReturn(response());

        mockMvc.perform(patch("/lost/items/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type":"LOST",
                                  "categoryId":1,
                                  "title":"검은색 지갑",
                                  "content":"학생증이 들어 있습니다.",
                                  "location":"본관 1층",
                                  "occurredDate":"2026-10-13"
                                }
                                """))
                .andExpect(status().isOk());

        verify(service).update(org.mockito.ArgumentMatchers.eq(10L), org.mockito.ArgumentMatchers.eq(7L),
                any(UpdateRequest.class));
    }

    @Test
    void deletesItemWithAuthenticatedAuthor() throws Exception {
        mockMvc.perform(delete("/lost/items/10"))
                .andExpect(status().isNoContent());

        verify(service).delete(10L, 7L);
    }

    private Response response() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 13, 17, 0);
        return new Response(
                10L, 7L, false, 1L, LostItemType.LOST, LostItemStatus.SEARCHING,
                "검은색 지갑", "학생증이 들어 있습니다.", "본관 1층",
                LocalDate.of(2026, 10, 13), LocalTime.of(15, 30), null, now, now,
                null, "찾는 중", List.of()
        );
    }
}
