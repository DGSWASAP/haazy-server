package com.haazy.org.backend.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.block.repository.UserBlockRepository;
import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.service.ChatRoomService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandWorkflowDto.*;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ResponseDecision;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.Stage;
import com.haazy.org.backend.errand.service.ErrandService;
import com.haazy.org.backend.errand.service.ErrandWorkflowService;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor.PreparedImage;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.report.repository.ReportRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:report-block;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
            "app.errands.review-scan-enabled=false"
        })
@AutoConfigureMockMvc
class ReportBlockIntegrationTest {
    private static final String REPORTS = "/api/users/me/reports";
    private static final String ADMIN = "/api/admin/reports";
    private static final String BLOCKS = "/api/users/me/blocks";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired ReportRepository reports;
    @Autowired UserBlockRepository blockRows;
    @Autowired BlockService blocks;
    @Autowired ChatRoomService rooms;
    @Autowired ChatService chat;
    @Autowired ErrandService errands;
    @Autowired ErrandWorkflowService workflow;
    @Autowired PointTransactionRepository points;
    @Autowired JdbcTemplate jdbc;

    private User owner;
    private User peer;
    private User outsider;
    private User admin;

    @BeforeEach
    void seed() {
        reports.deleteAllInBatch();
        blockRows.deleteAllInBatch();
        owner = user(UserGrade.BRONZE);
        peer = user(UserGrade.SILVER);
        outsider = user(UserGrade.GOLD);
        admin = user(UserGrade.ADMIN);
        if (jdbc.queryForObject("select count(*) from categories where id=1", Long.class) == 0) {
            jdbc.update("insert into categories(id,name,type) values(1,'심부름','ERRAND')");
        }
        points.saveAndFlush(new PointTransaction(owner, 5000, "테스트 원장", LocalDateTime.now()));
    }

    @Test
    void aPendingReportHasNoStandaloneMemoAndDismissalCanOmitTheNote() throws Exception {
        submit(owner, report("USER", peer.getId(), UUID.randomUUID(), "확인 요청"))
                .andExpect(status().isCreated());
        Long id = reports.findAll().getFirst().getId();
        String path = ADMIN + "/" + id;
        for (String request : List.of(
                "{\"resolutionNote\":\"검토 중\"}",
                "{\"status\":\"PENDING\",\"resolutionNote\":\"검토 중\"}")) {
            mvc.perform(json(admin, patch(path), request)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            var pending = reports.findById(id).orElseThrow();
            assertThat(pending.getStatus().name()).isEqualTo("PENDING");
            assertThat(pending.getResolutionNote()).isNull();
            assertThat(pending.getProcessedBy()).isNull();
            assertThat(pending.getProcessedAt()).isNull();
        }
        mvc.perform(json(admin, patch(path), "{\"status\":\"DISMISSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.status").value("DISMISSED"))
                .andExpect(jsonPath("$.resolutionNote").value(""));
    }

    @Test
    void reportIsPrivateAndAnAdministratorCanResolveItOnce() throws Exception {
        String body = report("USER", peer.getId(), UUID.randomUUID(), "신고 사유");
        mvc.perform(post(REPORTS).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        String location =
                submit(owner, body)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andExpect(jsonPath("$.targetAuthorId").doesNotExist())
                        .andReturn()
                        .getResponse()
                        .getHeader("Location");
        String id = location.substring(location.lastIndexOf('/') + 1);
        submit(owner, body)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", location));
        submit(owner, body.replace("신고 사유", "다른 사유"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPORT_REQUEST_CONFLICT"));
        assertThat(reports.count()).isEqualTo(1);
        mvc.perform(auth(peer, get(location))).andExpect(status().isNotFound());
        mvc.perform(auth(peer, get(REPORTS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(auth(owner, get(ADMIN))).andExpect(status().isForbidden());
        mvc.perform(auth(admin, get(ADMIN).param("status", "PENDING").param("size", "1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.content[0].reporter.nickname").value(owner.getNickname()))
                .andExpect(jsonPath("$.content[0].targetAuthor.id").value(peer.getId()))
                .andExpect(jsonPath("$.content[0].reporter.email").doesNotExist())
                .andExpect(jsonPath("$.content[0].reporterId").value(owner.getId()));

        String resolution = "{\"status\":\"RESOLVED\",\"resolutionNote\":\"운영자 확인\"}";
        mvc.perform(json(owner, patch(ADMIN + "/" + id), resolution))
                .andExpect(status().isForbidden());
        mvc.perform(json(admin, patch(ADMIN + "/" + id), resolution))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.status").value("RESOLVED"))
                .andExpect(jsonPath("$.processor.id").value(admin.getId()))
                .andExpect(jsonPath("$.processedBy").value(admin.getId()));
        var processedAt = reports.findById(Long.valueOf(id)).orElseThrow().getProcessedAt();
        mvc.perform(json(admin, patch(ADMIN + "/" + id), resolution)).andExpect(status().isOk());
        mvc.perform(json(admin, patch(ADMIN + "/" + id), "{\"status\":\"DISMISSED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPORT_ALREADY_PROCESSED"));
        assertThat(reports.findById(Long.valueOf(id)).orElseThrow().getProcessedAt())
                .isEqualTo(processedAt);
        mvc.perform(auth(owner, get(location)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolutionNote").doesNotExist());
        mvc.perform(auth(owner, get(REPORTS).param("size", "101")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aFractionalIdCannotBeCoercedIntoAnotherReportTarget() throws Exception {
        String body =
                report("USER", peer.getId(), UUID.randomUUID(), "신고 사유")
                        .replace(
                                "\"targetId\":" + peer.getId() + ",",
                                "\"targetId\":" + peer.getId() + ".5,");
        submit(owner, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(reports.count()).isZero();
    }

    @Test
    void aPrivateMessageCanOnlyBeReportedBySomeoneWhoCanReadIt() throws Exception {
        User member = user(UserGrade.BRONZE);
        Long room = rooms.createRoom(
                new ChatRoomDto.CreateRequest("그룹", Set.of(peer.getEmail(), member.getEmail())), owner.getEmail()).id();
        var message = chat.sendMessage(room, peer.getId(), text("신고된 메시지"));
        String body = report("CHAT_MESSAGE", message.id(), UUID.randomUUID(), "검토 요청");
        submit(outsider, body)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPORT_TARGET_NOT_FOUND"));
        rooms.addParticipant(room, outsider.getEmail(), owner.getEmail());
        submit(outsider, body)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPORT_TARGET_NOT_FOUND"));
        submit(peer, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REPORT_SELF_TARGET"));
        submit(owner, body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.containerId").value(room))
                .andExpect(jsonPath("$.target").doesNotExist());
        Long report = reports.findAll().getFirst().getId();
        mvc.perform(auth(admin, get(ADMIN + "/" + report)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target.available").value(true))
                .andExpect(jsonPath("$.target.text").value("신고된 메시지"));
    }

    @Test
    void reportedChatHistoryIsReadOnlyAndLimitedToItsRecordedRoom() throws Exception {
        Long room = rooms.direct(owner.getId(), peer.getId()).id();
        var first = chat.sendMessage(room, peer.getId(), text("첫 메시지"));
        var photo = new PreparedImage(new byte[] {1, 2, 3}, 1, 1);
        var attached = chat.sendPhoto(room, owner.getId(), UUID.randomUUID(), photo);
        Long other = rooms.direct(peer.getId(), outsider.getId()).id();
        var unrelated = chat.sendPhoto(other, peer.getId(), UUID.randomUUID(), photo);
        submit(owner, report("CHAT_MESSAGE", first.id(), UUID.randomUUID(), "신고"))
                .andExpect(status().isCreated());
        var path = ADMIN + "/" + reports.findAll().getFirst().getId() + "/messages";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(auth(owner, get(path))).andExpect(status().isForbidden());
        mvc.perform(auth(admin, get(path).param("size", "1")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.content[0].sender.nickname").value(peer.getNickname()))
                .andExpect(jsonPath("$.content[0].content").value("첫 메시지"));
        mvc.perform(auth(admin, get(path).param("size", "1").param("page", "1")))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.content[0].id").value(attached.id()))
                .andExpect(jsonPath("$.content[0].photoAvailable").value(true));
        String photoPath = path + "/" + attached.id() + "/photo";
        mvc.perform(auth(owner, get(photoPath))).andExpect(status().isForbidden());
        mvc.perform(auth(admin, get(photoPath))).andExpect(content().bytes(photo.bytes()));
        mvc.perform(auth(admin, get(path + "/" + unrelated.id() + "/photo")))
                .andExpect(status().isNotFound());
        chat.deletePhoto(room, attached.id(), owner.getId());
        mvc.perform(auth(admin, get(photoPath))).andExpect(status().isNotFound());
        submit(owner, report("USER", peer.getId(), UUID.randomUUID(), "회원 신고"))
                .andExpect(status().isCreated());
        var nonChat = reports.findAll().stream().filter(r -> r.getContainerId() == null).findFirst().orElseThrow();
        mvc.perform(auth(admin, get(ADMIN + "/" + nonChat.getId() + "/messages")))
                .andExpect(status().isNotFound());
    }

    @Test
    void reportRemainsReviewableAfterItsTargetIsRemoved() throws Exception {
        submit(owner, report("USER", peer.getId(), UUID.randomUUID(), "확인 요청"))
                .andExpect(status().isCreated());
        var entry = reports.findAll().getFirst();
        users.deleteById(peer.getId());
        mvc.perform(auth(admin, get(ADMIN + "/" + entry.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target.available").value(false))
                .andExpect(jsonPath("$.summary.targetAuthorId").value(peer.getId()))
                .andExpect(jsonPath("$.summary.report.reason").value("확인 요청"));
    }

    @Test
    void blockingRestrictsPrivateTextAndPhotosInBothDirectionsAndKeepsHistory() throws Exception {
        Long room = rooms.direct(owner.getId(), peer.getId()).id();
        var original = text("차단 전");
        var message = chat.sendMessage(room, owner.getId(), original);
        mvc.perform(auth(owner, put(BLOCKS + "/" + owner.getId())))
                .andExpect(status().isBadRequest());
        mvc.perform(auth(owner, put(BLOCKS + "/" + peer.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(peer.getId()))
                .andExpect(jsonPath("$.email").doesNotExist());
        mvc.perform(auth(owner, get(BLOCKS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(auth(peer, get(BLOCKS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        String messages = "/api/chat/rooms/" + room + "/messages";
        for (User actor : new User[] {owner, peer}) {
            mvc.perform(json(actor, post(messages), "{\"content\":\"새 개인 메시지\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("INTERACTION_BLOCKED"));
        }
        assertBlocked(
                () ->
                        chat.sendPhoto(
                                room,
                                peer.getId(),
                                UUID.randomUUID(),
                                new PreparedImage(new byte[] {1, 2, 3}, 1, 1)));
        assertBlocked(() -> rooms.direct(peer.getId(), owner.getId()));
        assertThat(chat.sendMessage(room, owner.getId(), original).id()).isEqualTo(message.id());
        mvc.perform(auth(peer, get(messages + "/sync")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));

        blocks.block(peer.getId(), owner.getId());
        mvc.perform(auth(owner, delete(BLOCKS + "/" + peer.getId())))
                .andExpect(status().isNoContent());
        mvc.perform(auth(owner, delete(BLOCKS + "/" + peer.getId())))
                .andExpect(status().isNoContent());
        assertBlocked(() -> chat.sendMessage(room, owner.getId(), text("상대가 설정한 차단")));
        blocks.unblock(peer.getId(), owner.getId());
        assertThat(chat.sendMessage(room, peer.getId(), text("차단 해제 후")).id())
                .isGreaterThan(message.id());
    }

    @Test
    void repeatedBlocksAreSerializedAndGroupChatRemainsAvailable() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> blocks.block(owner.getId(), peer.getId()));
            var second = pool.submit(() -> blocks.block(owner.getId(), peer.getId()));
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
        }
        assertThat(blockRows.count()).isEqualTo(1);
        var request =
                new ChatRoomDto.CreateRequest(
                        "공동 대화", Set.of(peer.getEmail(), outsider.getEmail()));
        Long group = rooms.createRoom(request, owner.getEmail()).id();
        assertThat(chat.sendMessage(group, peer.getId(), text("공동 대화 메시지")).id()).isPositive();
    }

    @Test
    void aBlockStopsNewApplicationsAndSelectionButKeepsCompletionAndCancellationUsable() {
        Long first = createErrand();
        Long second = createErrand();
        Long third = createErrand();
        var firstApplication = apply(first);
        var secondApplication = apply(second);
        blocks.block(peer.getId(), owner.getId());
        assertBlocked(() -> apply(third));
        assertBlocked(() -> workflow.select(first, firstApplication.id(), owner.getId()));
        assertThat(workflow.getWorkflow(first, owner.getId()).workflowStatus())
                .isEqualTo(Stage.MATCHING);
        assertThat(points.balance(peer.getId())).isZero();

        blocks.unblock(peer.getId(), owner.getId());
        workflow.select(first, firstApplication.id(), owner.getId());
        workflow.select(second, secondApplication.id(), owner.getId());
        blocks.block(owner.getId(), peer.getId());
        var completion =
                workflow.requestCompletion(
                        first, peer.getId(), new ActionRequest(UUID.randomUUID(), "완료 요청"));
        var completed =
                workflow.respond(
                        first,
                        completion.currentAction().id(),
                        owner.getId(),
                        new RespondRequest(ResponseDecision.AGREE, "완료 확인"));
        assertThat(completed.workflowStatus()).isEqualTo(Stage.COMPLETED);
        assertThat(completed.fundingStatus()).isEqualTo(PointHoldState.SETTLED);
        var cancellation =
                workflow.requestCancellation(
                        second, owner.getId(), new ActionRequest(UUID.randomUUID(), "취소 요청"));
        var cancelled =
                workflow.respond(
                        second,
                        cancellation.currentAction().id(),
                        peer.getId(),
                        new RespondRequest(ResponseDecision.AGREE, "취소 동의"));
        assertThat(cancelled.workflowStatus()).isEqualTo(Stage.CANCELLED);
        assertThat(cancelled.fundingStatus()).isEqualTo(PointHoldState.RELEASED);
        assertThat(points.balance(peer.getId())).isEqualTo(1000);
        assertThat(points.balance(owner.getId())).isEqualTo(4000);
    }

    @Test
    void generatedOpenApiContainsMemberAndAdminModerationRoutes() throws Exception {
        var spec =
                mvc.perform(auth(admin, get("/v3/api-docs/haazy")))
                        .andExpect(status().isOk())
                        .andExpect(
                                jsonPath("$.paths['/api/users/me/reports'].post.responses['201']")
                                        .exists())
                        .andExpect(
                                jsonPath(
                                                "$.paths['/api/admin/reports/{id}'].patch.responses['403']")
                                        .exists())
                        .andExpect(
                                jsonPath(
                                                "$.paths['/api/users/me/blocks/{userId}'].delete.responses['204']")
                                        .exists())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        Path output = Path.of("build/api-docs/haazy-report-block.json");
        Files.createDirectories(output.getParent());
        Files.writeString(output, spec);
    }

    private User user(UserGrade grade) {
        return users.saveAndFlush(
                User.builder()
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

    private MockHttpServletRequestBuilder json(
            User actor, MockHttpServletRequestBuilder request, String body) {
        return auth(actor, request).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions submit(User actor, String body) throws Exception {
        return mvc.perform(json(actor, post(REPORTS), body));
    }

    private String report(String type, Long id, UUID request, String reason) {
        return """
               {"targetType":"%s","targetId":%d,"requestId":"%s","reason":"%s"}
               """
                .formatted(type, id, request, reason);
    }

    private ChatMessageRequestDto text(String content) {
        return new ChatMessageRequestDto(null, content, UUID.randomUUID());
    }

    private Long createErrand() {
        var request = new ErrandDto();
        ReflectionTestUtils.setField(request, "categoryId", 1L);
        ReflectionTestUtils.setField(request, "title", "심부름");
        ReflectionTestUtils.setField(request, "price", 1000);
        return errands.createErrand(owner.getId(), request);
    }

    private ApplicationResponse apply(Long errand) {
        return workflow.apply(
                errand, peer.getId(), new ApplicationRequest(UUID.randomUUID(), "신청"));
    }

    private void assertBlocked(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        failure ->
                                assertThat(failure.getErrorCode())
                                        .isEqualTo(ErrorCode.INTERACTION_BLOCKED));
    }
}
