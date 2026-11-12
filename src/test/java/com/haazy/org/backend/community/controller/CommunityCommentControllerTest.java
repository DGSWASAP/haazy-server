package com.haazy.org.backend.community.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.community.dto.CommunityCommentDto.Request;
import com.haazy.org.backend.community.dto.CommunityCommentDto.Response;
import com.haazy.org.backend.community.service.CommunityCommentService;
import com.haazy.org.backend.exception.GlobalExceptionHandler;
import com.haazy.org.backend.security.JwtPrincipal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CommunityCommentControllerTest {

    private final CommunityCommentService service = mock(CommunityCommentService.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        JwtPrincipal principal = new JwtPrincipal(4L, "author@example.com", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null));
        mockMvc = MockMvcBuilders.standaloneSetup(new CommunityCommentController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createsReplyUnderComment() throws Exception {
        when(service.createReply(10L, 1L, 4L, new Request("대댓글")))
                .thenReturn(new Response(2L, 10L, 1L, 4L, "작성자", "대댓글",
                        LocalDateTime.of(2026, 9, 22, 17, 0)));

        mockMvc.perform(post("/community/posts/10/comments/1/replies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"대댓글\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentId").value(1))
                .andExpect(jsonPath("$.authorId").value(4));
    }

    @Test
    void rejectsBlankReplyContent() throws Exception {
        mockMvc.perform(post("/community/posts/10/comments/1/replies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void deletesReplyWithAuthenticatedAuthor() throws Exception {
        mockMvc.perform(delete("/community/posts/10/comments/1/replies/2"))
                .andExpect(status().isNoContent());

        verify(service).deleteReply(10L, 1L, 2L, 4L);
    }
}
