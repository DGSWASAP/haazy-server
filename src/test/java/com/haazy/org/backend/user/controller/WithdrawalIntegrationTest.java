package com.haazy.org.backend.user.controller;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.chat.security.ChatSessionExpiry;
import com.haazy.org.backend.chat.security.StompUser;
import com.haazy.org.backend.chat.service.ChatRoomService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.community.entity.CommunityComment;
import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.point.repository.WithdrawalPointReceiptRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.settings.entity.NotificationPreference;
import com.haazy.org.backend.settings.repository.NotificationPreferenceRepository;
import com.haazy.org.backend.user.entity.EmailVerification;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;

import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import com.haazy.org.backend.lost.entity.LostItem;
import com.haazy.org.backend.lost.entity.LostItemType;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.errand.repository.ErrandApplicationRepository;
import com.haazy.org.backend.point.entity.ErrandPointHold;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:withdrawal;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
            "app.info.terms-url=https://example.invalid/terms#child-safety",
            "app.info.terms-version=test-v2"
        })
@AutoConfigureMockMvc
class WithdrawalIntegrationTest {
    @Autowired ErrandApplicationRepository applications;
    @Autowired ErrandPointHoldRepository holds;
    @Autowired LostItemRepository lostItems;

    private static final String PATH = "/api/users/me/withdrawal";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtProvider jwt;
    @Autowired UserRepository users;
    @Autowired PointTransactionRepository points;
    @Autowired WithdrawalPointReceiptRepository receipts;
    @Autowired ErrandRepository errands;
    @Autowired RefreshSessionService sessions;
    @Autowired EmailVerificationRepository verifications;
    @Autowired NotificationPreferenceRepository preferences;
    @Autowired ChatRoomService rooms;
    @Autowired ChatService chat;
    @Autowired ChatSessionExpiry socketExpiry;
    @Autowired ChatRoomRepository chatRooms;
    @Autowired ChatMessageRepository messages;
    @Autowired CommunityPostRepository posts;
    @Autowired CommunityCommentRepository comments;

    @Test
    void requiresExplicitConsentAndSameAccountAndSession() throws Exception {
        User user = user();
        String authorization = bearer(sessions.issue(user).accessToken());
        String confirmation = preview(authorization);

        confirm(authorization, confirmation, "false")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WITHDRAWAL_CONSENT_REQUIRED"));
        confirm(authorization, confirmation, "\"true\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        confirm(bearer(jwt.createAccessToken(user())), confirmation, "true")
                .andExpect(status().isConflict());
        confirm(bearer(sessions.issue(user).accessToken()), confirmation, "true")
                .andExpect(status().isConflict());
        confirm(authorization, authorization.substring("Bearer ".length()), "true")
                .andExpect(status().isConflict());
        mvc.perform(get("/api/users/me").header("Authorization", bearer(confirmation)))
                .andExpect(status().isUnauthorized());

        assertThat(receipts.existsById(user.getId())).isFalse();
        confirm(authorization, confirmation, "true").andExpect(status().isNoContent());
        assertThat(receipts.findById(user.getId()).orElseThrow().getAmount()).isZero();
        assertThat(pointRows(user)).isZero();
    }

    @Test
    void rechecksBalanceAndPendingApplicationAtConfirmation() throws Exception {
        User applicant = user();
        String authorization = bearer(jwt.createAccessToken(applicant));
        points.save(new PointTransaction(applicant, 100, "적립", LocalDateTime.now()));
        String original = preview(authorization);
        points.save(new PointTransaction(applicant, -25, "사용", LocalDateTime.now()));
        confirm(authorization, original, "true")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WITHDRAWAL_CONFIRMATION_CHANGED"));

        String current = preview(authorization);
        Long errandId = errands.save(new Errand(user().getId(), 1L, "모집 중", "", 0)).getId();
        String applicationUrl = "/api/errands/" + errandId + "/applications";
        var applied =
                mvc.perform(
                                post(applicationUrl)
                                        .header("Authorization", authorization)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"requestId\":\""
                                                        + UUID.randomUUID()
                                                        + "\",\"message\":\"신청합니다\"}"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();
        long applicationId = json.readTree(applied.getContentAsString()).path("id").asLong();

        mvc.perform(get(PATH).header("Authorization", authorization))
                .andExpect(jsonPath("$.pointBalance").value(75))
                .andExpect(jsonPath("$.pendingApplicationCount").value(1))
                .andExpect(jsonPath("$.blockers").isEmpty());
        confirm(authorization, current, "true")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WITHDRAWAL_CONFIRMATION_CHANGED"));
        assertThat(receipts.existsById(applicant.getId())).isFalse();
        assertThat(points.balance(applicant.getId())).isEqualTo(75);

        confirm(authorization, preview(authorization), "true").andExpect(status().isNoContent());
        assertThat(applications.findById(applicationId).orElseThrow().getStatus().name()).isEqualTo("WITHDRAWN");
        assertThat(errands.findById(errandId).orElseThrow().getStatus()).isEqualTo("MATCHING");
        assertThat(receipts.findById(applicant.getId()).orElseThrow().getAmount()).isEqualTo(75);
    }

    @Test
    void clearsLoginAndProfileDataAndClosesEverySession() throws Exception {
        User user = user();
        var login = sessions.issue(user);
        var second = sessions.issue(user);
        String authorization = bearer(login.accessToken());
        String priorEmail = user.getEmail();
        String confirmation = preview(authorization);
        var verification = new EmailVerification(priorEmail);
        verification.issueCode(
                "test-code-hash", LocalDateTime.now(), LocalDateTime.now().plusMinutes(1));
        verifications.save(verification);
        preferences.save(new NotificationPreference(user.getId()));
        Long sessionId = jwt.getPrincipal(jwt.parseClaims(login.accessToken())).sessionId();
        WebSocketSession socket = connectSocket(user, sessionId);
        mvc.perform(
                        put("/api/push/devices/" + UUID.randomUUID())
                                .header("Authorization", authorization)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"platform\":\"ANDROID\",\"token\":\"withdrawal-test-device-token\"}"))
                .andExpect(status().isOk());
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from push_devices where user_id=?",
                                Long.class,
                                user.getId()))
                .isEqualTo(1);

        confirm(authorization, confirmation, "true")
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));

        User retained = users.findById(user.getId()).orElseThrow();
        assertThat(retained.isWithdrawn()).isTrue();
        assertThat(retained.getEmail()).endsWith("@deleted.invalid").isNotEqualTo(priorEmail);
        assertThat(retained.getPassword()).isEmpty();
        assertThat(retained.getGoogleSubject()).isNull();
        assertThat(retained.getName()).isEqualTo(User.WITHDRAWN_NICKNAME);
        assertThat(retained.getNickname()).isEqualTo(User.WITHDRAWN_NICKNAME);
        assertThat(retained.getIntroduction()).isEmpty();
        assertThat(retained.getAvatarId()).isEqualTo("default");
        assertThat(retained.getSecurityVersion()).isEqualTo(user.getSecurityVersion() + 1);
        assertThat(users.findByEmail(priorEmail)).isEmpty();
        assertThat(preferences.existsById(user.getId())).isFalse();
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from email_verifications where email=?",
                                Long.class,
                                priorEmail))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from push_devices where user_id=?",
                                Long.class,
                                user.getId()))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from refresh_sessions where user_id=?",
                                Long.class,
                                user.getId()))
                .isZero();
        verify(socket, timeout(3000))
                .close(CloseStatus.POLICY_VIOLATION.withReason("Account security changed"));

        confirm(authorization, confirmation, "true").andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", bearer(second.accessToken())))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        post("/auth/user/refresh")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"refreshToken\":\"" + login.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/users/" + user.getId() + "/profile")
                                .header("Authorization", bearer(jwt.createAccessToken(user()))))
                .andExpect(status().isNotFound());
        mvc.perform(
                        delete("/auth/admin/users/{email}", retained.getEmail())
                                .header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isNotFound());
        assertThat(receipts.existsById(user.getId())).isTrue();
    }

    @Test
    void preservesSharedContentAndSignupHistoryWithoutReattachingTheNewAccount() throws Exception {
        String email = "withdrawal-" + UUID.randomUUID() + "@dgsw.hs.kr";
        signup(email)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.signupBonusPoints").value(100));
        User author = users.findByEmail(email).orElseThrow();
        User peer = user();
        String oldAuthorization = bearer(jwt.createAccessToken(author));
        String peerAuthorization = bearer(jwt.createAccessToken(peer));
        var post =
                posts.save(
                        CommunityPost.builder()
                                .authorId(author.getId())
                                .categoryId(1L)
                                .title("공동 게시물")
                                .content("보존할 글")
                                .build());
        comments.save(
                CommunityComment.builder()
                        .postId(post.getId())
                        .authorId(author.getId())
                        .content("보존할 댓글")
                        .build());
        Long direct =
                rooms.createRoom(
                                new ChatRoomDto.CreateRequest("대화", Set.of(peer.getEmail())),
                                author.getId())
                        .id();
        Long group =
                rooms.createRoom(
                                new ChatRoomDto.CreateRequest(
                                        "그룹", Set.of(user().getEmail(), user().getEmail())),
                                peer.getId())
                        .id();
        rooms.addParticipant(group, email, peer.getId());
        var message =
                chat.sendMessage(
                        direct,
                        author.getId(),
                        new ChatMessageRequestDto(null, "보존할 메시지", UUID.randomUUID()));
        var legacy =
                messages.save(
                        ChatMessage.builder()
                                .chatRoomId(direct)
                                .sender(" " + email.toUpperCase(Locale.ROOT) + " ")
                                .content("이전 메시지")
                                .createdAt(LocalDateTime.now())
                                .build());
        var report =
                mvc.perform(
                                post("/api/users/me/reports")
                                        .header("Authorization", oldAuthorization)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
{"requestId":"%s","targetType":"USER","targetId":%d,"reason":"보존할 신고"}
"""
                                                        .formatted(
                                                                UUID.randomUUID(), peer.getId())))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse();
        long reportId = json.readTree(report.getContentAsString()).path("id").asLong();
        String blockUrl = "/api/users/me/blocks/" + author.getId();
        mvc.perform(put(blockUrl).header("Authorization", peerAuthorization))
                .andExpect(status().isOk());

        confirm(oldAuthorization, preview(oldAuthorization), "true")
                .andExpect(status().isNoContent());
        assertThat(points.balance(author.getId())).isZero();
        assertThat(pointRows(author)).isEqualTo(2);
        assertThat(receipts.findById(author.getId()).orElseThrow().getAmount()).isEqualTo(100);
        String alias = users.findById(author.getId()).orElseThrow().getEmail();
        assertThat(chatRooms.findById(direct).orElseThrow().getCreatorEmail()).isEqualTo(alias);
        assertThat(messages.findById(message.id()).orElseThrow().getSender()).isEqualTo(alias);
        assertThat(messages.findById(legacy.getId()).orElseThrow().getSender()).isEqualTo(alias);
        assertThat(
                        jdbc.queryForObject(
                                "select participant_email from chat_room_join_cutoffs where"
                                    + " chat_room_id=?",
                                String.class,
                                group))
                .isEqualTo(alias);

        mvc.perform(
                        get("/community/posts/{id}", post.getId())
                                .header("Authorization", peerAuthorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorNickname").value("탈퇴한 회원"))
                .andExpect(jsonPath("$.authorWithdrawn").value(true))
                .andExpect(jsonPath("$.content").value("보존할 글"));
        mvc.perform(
                        get("/community/posts/{id}/comments", post.getId())
                                .header("Authorization", peerAuthorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].authorNickname").value(User.WITHDRAWN_NICKNAME))
                .andExpect(jsonPath("$[0].content").value("보존할 댓글"));
        mvc.perform(get("/api/chat/rooms/{id}", direct).header("Authorization", peerAuthorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].nickname").value(User.WITHDRAWN_NICKNAME))
                .andExpect(jsonPath("$.members[0].available").value(false))
                .andExpect(content().string(not(containsString(email))));
        mvc.perform(
                        get("/api/chat/rooms/{id}/messages", direct)
                                .header("Authorization", peerAuthorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("보존할 메시지"))
                .andExpect(jsonPath("$[0].senderNickname").value(User.WITHDRAWN_NICKNAME))
                .andExpect(jsonPath("$[0].senderAvailable").value(false))
                .andExpect(jsonPath("$[1].content").value("이전 메시지"))
                .andExpect(content().string(not(containsString(email))));
        mvc.perform(
                        get("/api/admin/reports/{id}", reportId)
                                .header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.reporterId").value(author.getId()))
                .andExpect(jsonPath("$.summary.report.reason").value("보존할 신고"));
        mvc.perform(delete(blockUrl).header("Authorization", peerAuthorization))
                .andExpect(status().isNoContent());

        signup(email)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.signupBonusPoints").value(0))
                .andExpect(jsonPath("$.signupBonusStatus").value("ALREADY_PAID"));
        User rejoined = users.findByEmail(email).orElseThrow();
        assertThat(rejoined.getId()).isNotEqualTo(author.getId());
        mvc.perform(
                        get("/api/chat/rooms/{id}/messages", direct)
                                .header("Authorization", bearer(jwt.createAccessToken(rejoined))))
                .andExpect(status().isForbidden());
    }

    @Test
    void cannotAutoReleaseAnUnrelatedHoldOrCancelAfterAssignment() throws Exception {
        var owner = user();
        var auth = bearer(jwt.createAccessToken(owner));
        var open = errands.save(new Errand(owner.getId(), 1L, "모집", "", 0));
        mvc.perform(get(PATH).header("Authorization", auth))
                .andExpect(jsonPath("$.matchingCount").value(1));
        var token = preview(auth);
        holds.save(new ErrandPointHold(999999L, owner.getId(), 0));
        confirm(auth, token, "true").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WITHDRAWAL_BLOCKED"));
        assertThat(errands.findById(open.getId()).orElseThrow().isMatching()).isTrue();
        assertThat(holds.findByErrandId(999999L).orElseThrow().getState().name()).isEqualTo("RESERVED");

        var requester = user();
        var requesterAuth = bearer(jwt.createAccessToken(requester));
        var assigned = errands.save(new Errand(requester.getId(), 1L, "선정", "", 0));
        var first = preview(requesterAuth);
        assigned.assignFundedPerformer(user().getId());
        errands.save(assigned);
        confirm(requesterAuth, first, "true").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WITHDRAWAL_BLOCKED"));
        assertThat(errands.findById(assigned.getId()).orElseThrow().isInProgress()).isTrue();
        assertThat(receipts.existsById(requester.getId())).isFalse();
    }

    @Test
    void marksOnlyWithdrawnAuthorsOnRetainedListsAndDetails() throws Exception {
        var author = user();
        var peer = user();
        var auth = bearer(jwt.createAccessToken(author));
        var reader = bearer(jwt.createAccessToken(peer));
        var mine = errands.save(new Errand(author.getId(), 1L, "모집 글", "", 0));
        var other = errands.save(new Errand(peer.getId(), 1L, "다른 글", "", 0));
        var post = posts.save(CommunityPost.builder().categoryId(1L).authorId(author.getId())
                .title("커뮤니티").content("보존").build());
        var lost = lostItems.save(LostItem.builder().authorId(author.getId()).categoryId(1L)
                .type(LostItemType.LOST).title("분실").content("보존").location("학교")
                .occurredDate(LocalDate.now()).build());
        var found = lostItems.save(LostItem.builder().authorId(peer.getId()).categoryId(1L)
                .type(LostItemType.FOUND).title("습득").content("보존").location("학교")
                .occurredDate(LocalDate.now()).build());

        String token = preview(auth);
        assertThat(errands.findById(mine.getId()).orElseThrow().isMatching()).isTrue();
        confirm(auth, token, "true").andExpect(status().isNoContent());
        mvc.perform(get("/api/errands").header("Authorization", reader))
                .andExpect(jsonPath("$.content[?(@.id==" + mine.getId() + ")].authorWithdrawn",
                        org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.content[?(@.id==" + other.getId() + ")].status",
                        org.hamcrest.Matchers.contains("MATCHING")));
        mvc.perform(get("/community/posts").header("Authorization", reader))
                .andExpect(jsonPath("$[?(@.id==" + post.getId() + ")].authorWithdrawn",
                        org.hamcrest.Matchers.contains(true)));
        mvc.perform(get("/lost/items").header("Authorization", reader))
                .andExpect(jsonPath("$[?(@.id==" + lost.getId() + ")].authorWithdrawn",
                        org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$[?(@.id==" + found.getId() + ")].authorWithdrawn",
                        org.hamcrest.Matchers.contains(false)));
        mvc.perform(get("/lost/items/" + lost.getId()).header("Authorization", reader))
                .andExpect(jsonPath("$.authorWithdrawn").value(true))
                .andExpect(jsonPath("$.content").value("보존"));
        mvc.perform(get("/lost/items/" + found.getId()).header("Authorization", reader))
                .andExpect(jsonPath("$.authorWithdrawn").value(false));
    }

    @Test
    void adminDeletionRemovesChatEmailAndPreservesThePeersHistory() throws Exception {
        User target = user();
        User peer = user();
        String targetSession = bearer(sessions.issue(target).accessToken());
        String peerSession = bearer(sessions.issue(peer).accessToken());
        Long roomId = rooms.createRoom(
                new ChatRoomDto.CreateRequest("대화", Set.of(peer.getEmail())), target.getId()).id();
        var sent = chat.sendMessage(roomId, target.getId(),
                new ChatMessageRequestDto(null, "보존할 메시지", UUID.randomUUID()));
        var legacy = messages.save(ChatMessage.builder().chatRoomId(roomId)
                .sender(target.getEmail().toUpperCase(Locale.ROOT)).content("이전 메시지")
                .createdAt(LocalDateTime.now()).build());

        mvc.perform(delete("/auth/admin/users/{email}", target.getEmail())
                        .header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isNoContent());

        assertThat(users.findById(target.getId())).isEmpty();
        var room = chatRooms.findById(roomId).orElseThrow();
        String alias = room.getCreatorEmail();
        assertThat(alias).startsWith("withdrawn-").endsWith("@deleted.invalid");
        assertThat(room.getParticipants()).containsExactlyInAnyOrder(peer.getEmail(), alias);
        assertThat(messages.findById(legacy.getId()).orElseThrow().getSender()).isEqualTo(alias);
        mvc.perform(get("/api/users/me").header("Authorization", targetSession))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/chat/rooms/{id}", roomId).header("Authorization", peerSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastMessage.id").value(sent.id()))
                .andExpect(jsonPath("$.lastMessage.senderAvailable").value(false))
                .andExpect(content().string(not(containsString(target.getEmail()))));
        mvc.perform(get("/api/chat/rooms/{id}/messages", roomId).header("Authorization", peerSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("보존할 메시지"))
                .andExpect(jsonPath("$[0].senderId").value(target.getId()));
    }

    @Test
    void rollsBackForfeitureAndAccountChangesWhenAnonymizationFails() throws Exception {
        User user = user();
        String authorization = bearer(sessions.issue(user).accessToken());
        points.save(new PointTransaction(user, 20, "적립", LocalDateTime.now()));
        Long roomId = rooms.direct(user.getId(), user().getId()).id();
        var sent =
                chat.sendMessage(
                        roomId,
                        user.getId(),
                        new ChatMessageRequestDto(null, "보존할 메시지", UUID.randomUUID()));
        var matching = errands.save(new Errand(user.getId(), 1L, "보존할 모집 글", "", 10));
        holds.save(new ErrandPointHold(matching.getId(), user.getId(), 10));
        String confirmation = preview(authorization);
        jdbc.execute(
                """
                alter table chat_messages add constraint reject_sender_anonymization
                check (id <> %d or sender not like 'withdrawn-%%')
                """
                        .formatted(sent.id()));
        try {
            confirm(authorization, confirmation, "true")
                    .andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("alter table chat_messages drop constraint reject_sender_anonymization");
        }

        assertThat(receipts.existsById(user.getId())).isFalse();
        assertThat(points.balance(user.getId())).isEqualTo(20);
        assertThat(errands.findById(matching.getId()).orElseThrow().getStatus()).isEqualTo("MATCHING");
        assertThat(holds.findByErrandId(matching.getId()).orElseThrow().getState().name()).isEqualTo("RESERVED");
        assertThat(users.findById(user.getId()).orElseThrow().isWithdrawn()).isFalse();
        assertThat(messages.findById(sent.id()).orElseThrow().getSender())
                .isEmpty();
        mvc.perform(get("/api/users/me").header("Authorization", authorization))
                .andExpect(status().isOk());
        confirm(authorization, confirmation, "true").andExpect(status().isNoContent());
        assertThat(errands.findById(matching.getId()).orElseThrow().getStatus()).isEqualTo("CANCELLED");
        assertThat(holds.findByErrandId(matching.getId()).orElseThrow().getState().name()).isEqualTo("RELEASED");
        mvc.perform(get("/api/errands/" + matching.getId()).header("Authorization", bearer(jwt.createAccessToken(user()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorWithdrawn").value(true));
    }

    @Test
    void concurrentConfirmationConsumesTheBalanceOnlyOnce() throws Exception {
        User user = user();
        String authorization = bearer(jwt.createAccessToken(user));
        points.save(new PointTransaction(user, 35, "적립", LocalDateTime.now()));
        String confirmation = preview(authorization);
        var start = new CountDownLatch(1);
        Callable<Integer> request =
                () -> {
                    assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                    return confirm(authorization, confirmation, "true")
                            .andReturn()
                            .getResponse()
                            .getStatus();
                };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(request);
            var second = executor.submit(request);
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 401);
        }
        assertThat(receipts.findById(user.getId()).orElseThrow().getAmount()).isEqualTo(35);
        assertThat(points.balance(user.getId())).isZero();
        assertThat(pointRows(user)).isEqualTo(2);
    }

    @Test
    void publishesWithdrawalContractInSwagger() throws Exception {
        String spec =
                mvc.perform(
                                get("/v3/api-docs/haazy")
                                        .header("Authorization", adminBearer(users, jwt)))
                        .andExpect(status().isOk())
                        .andExpect(
                                jsonPath("$.paths['" + PATH + "'].get.responses['200']").exists())
                        .andExpect(
                                jsonPath("$.paths['" + PATH + "'].post.security[0].bearerAuth")
                                        .isArray())
                        .andExpect(
                                jsonPath("$.paths['" + PATH + "'].post.responses['204']").exists())
                        .andExpect(
                                jsonPath("$.paths['" + PATH + "'].post.responses['409']").exists())
                        .andExpect(
                                jsonPath(
                                                "$.components.schemas.WithdrawalConfirmationRequest.properties.consent.type")
                                        .value("boolean"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        Path output = Path.of("build/api-docs/haazy-withdrawal.json");
        Files.createDirectories(output.getParent());
        Files.writeString(output, spec);
    }

    private String preview(String authorization) throws Exception {
        var response =
                mvc.perform(get(PATH).header("Authorization", authorization))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.blockers").isEmpty())
                        .andExpect(jsonPath("$.confirmationToken").isString())
                        .andReturn()
                        .getResponse();
        return json.readTree(response.getContentAsString()).path("confirmationToken").asText();
    }

    private ResultActions confirm(String authorization, String confirmation, String consent)
            throws Exception {
        return mvc.perform(
                post(PATH)
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"consent\":"
                                        + consent
                                        + ",\"confirmationToken\":\""
                                        + confirmation
                                        + "\"}"));
    }

    private ResultActions signup(String email) throws Exception {
        String token = UUID.randomUUID().toString();
        var verification = new EmailVerification(email);
        verification.issueCode(
                "test-code-hash", LocalDateTime.now(), LocalDateTime.now().plusMinutes(1));
        String hash =
                HexFormat.of()
                        .formatHex(
                                MessageDigest.getInstance("SHA-256")
                                        .digest(token.getBytes(StandardCharsets.UTF_8)));
        verification.markVerified(hash, LocalDateTime.now().plusMinutes(15));
        verifications.save(verification);
        return mvc.perform(
                post("/auth/user/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                """
{"email":"%s","emailVerificationToken":"%s","password":"Password1!",
 "name":"이름","nickname":"닉네임","termsVersion":"test-v2"}
"""
                                        .formatted(email, token)));
    }

    private WebSocketSession connectSocket(User user, Long sessionId) throws Exception {
        String socketId = UUID.randomUUID().toString();
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn(socketId);
        when(socket.getRemoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 60123));
        when(socket.isOpen()).thenReturn(true);
        socketExpiry.decorate(mock(WebSocketHandler.class)).afterConnectionEstablished(socket);
        socketExpiry.schedule(
                socketId,
                new StompUser(
                        user.getId(),
                        user.getEmail(),
                        Instant.now().plusSeconds(60),
                        user.getSecurityVersion(),
                        sessionId));
        return socket;
    }

    private User user() {
        return users.save(
                User.builder()
                        .email(UUID.randomUUID() + "@example.com")
                        .password("test-only-placeholder")
                        .name("이름")
                        .nickname("닉네임")
                        .introduction("소개")
                        .avatarId("star")
                        .googleSubject(UUID.randomUUID().toString())
                        .grade(UserGrade.SILVER)
                        .build());
    }

    private long pointRows(User user) {
        return jdbc.queryForObject(
                "select count(*) from point_transactions where user_id=?",
                Long.class,
                user.getId());
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
