package com.haazy.org.backend.errand;

import static com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.block.repository.UserBlockRepository;
import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandWorkflowDto.*;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.*;
import com.haazy.org.backend.errand.service.*;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.repository.*;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:errand-workflow;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "app.errands.review-scan-enabled=false"})
@AutoConfigureMockMvc @Import(ErrandWorkflowIntegrationTest.TimeConfig.class)
class ErrandWorkflowIntegrationTest {
    @TestConfiguration static class TimeConfig {
        @Bean @Primary MutableClock workflowTestClock() {return new MutableClock();}
    }
    static class MutableClock extends Clock {
        final AtomicReference<Instant> value=new AtomicReference<>();
        private final ThreadLocal<Instant> nextRead = new ThreadLocal<>();
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
        public Instant instant(){
            var first = nextRead.get();
            if (first == null) return value.get();
            nextRead.remove();
            return first;
        }
        void stepAtNextRead(Instant before, Instant after) {
            nextRead.set(before);
            value.set(after);
        }
        void advance(Duration d){value.updateAndGet(i->i.plus(d));}
    }
    @Autowired MockMvc mvc;
    @Autowired MutableClock clock;
    @Autowired ErrandWorkflowService flow;
    @Autowired ErrandReviewScanner scanner;
    @Autowired ErrandService errandsService;
    @MockitoSpyBean ErrandRepository errands;
    @Autowired ErrandApplicationRepository applications;
    @Autowired ErrandActionRepository actions;
    @Autowired ErrandOperationKeyRepository keys;
    @Autowired ErrandReviewOpinionRepository opinions;
    @Autowired ErrandPointHoldRepository holds;
    @Autowired PointTransactionRepository ledger;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired BlockService blockService;
    @Autowired UserBlockRepository userBlocks;
    @Autowired PlatformTransactionManager transactions;
    User owner,performer,other,admin;

    @BeforeEach void seed() {
        userBlocks.deleteAll();keys.deleteAll();opinions.deleteAll();actions.deleteAll();applications.deleteAll();holds.deleteAll();errands.deleteAll();
        ledger.deleteAll();users.deleteAll();
        clock.value.set(Instant.parse("2026-11-10T00:00:00Z"));
        owner=user(UserGrade.BRONZE);performer=user(UserGrade.SILVER);other=user(UserGrade.GOLD);admin=user(UserGrade.ADMIN);
        ledger.saveAndFlush(new PointTransaction(owner,10000,"테스트 초기 원장",LocalDateTime.now()));
        if(jdbc.queryForObject("select count(*) from categories where id=1",Long.class)==0)
            jdbc.update("insert into categories(id,name,type) values(1,'심부름','ERRAND')");
    }

    @Test void applicationsArePrivateIdempotentAndUseJwtIdentity() throws Exception {
        Long id=create();UUID request=UUID.randomUUID();
        mvc.perform(post(path(id)+"/applications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\""+request+"\"}")).andExpect(status().isUnauthorized());
        mvc.perform(json(owner,post(path(id)+"/applications"),"{\"requestId\":\""+request+"\"}"))
                .andExpect(status().isForbidden());
        var first=flow.apply(id,performer.getId(),new ApplicationRequest(request,"도와드려요"));
        var alias=flow.apply(id,performer.getId(),new ApplicationRequest(UUID.randomUUID(),"다른 설명"));
        assertThat(alias.id()).isEqualTo(first.id());assertThat(alias.message()).isEqualTo("도와드려요");
        flow.apply(id,other.getId(),new ApplicationRequest(UUID.randomUUID(),"신청"));
        mvc.perform(auth(owner,get(path(id)+"/applications")).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].applicantId").value(performer.getId()))
                .andExpect(jsonPath("$.content[0].email").doesNotExist());
        mvc.perform(auth(performer,get(path(id)+"/applications"))).andExpect(status().isForbidden());
        mvc.perform(auth(admin,get(path(id)+"/applications"))).andExpect(status().isForbidden());
        mvc.perform(auth(performer,get("/api/errands/me/applications"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test void withdrawalAndReapplicationDoNotLetDelayedRetriesResurrectAnOldApplication() {
        Long id=create();UUID alias=UUID.randomUUID();
        var first=apply(id,performer);
        flow.apply(id,performer.getId(),new ApplicationRequest(alias,"재시도"));
        flow.withdraw(id,first.id(),performer.getId());
        flow.withdraw(id,first.id(),performer.getId());
        var second=apply(id,performer);
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(flow.apply(id,performer.getId(),new ApplicationRequest(alias,"늦은 재시도")).status())
                .isEqualTo(ApplicationStatus.WITHDRAWN);
        assertThat(applications.findByErrand_IdAndApplicantIdAndStatus(id,performer.getId(),ApplicationStatus.APPLIED)
                .orElseThrow().getId()).isEqualTo(second.id());
        denied(()->flow.withdraw(id,second.id(),other.getId()));
    }

    @Test void simultaneousApplicationsAndSelectionsProduceOneSelectedPerformer() throws Exception {
        Long id=create();
        var duplicates=race(3,i->apply(id,performer));
        assertThat(duplicates.stream().map(ApplicationResponse::id).distinct()).hasSize(1);
        var second=apply(id,other);
        var first=duplicates.getFirst();
        List<Boolean> selected=race(2,i->{
            try {flow.select(id,i==0?first.id():second.id(),owner.getId());return true;}
            catch(BusinessException error){assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ERRAND_STATE_CONFLICT);return false;}
        });
        assertThat(selected).containsExactlyInAnyOrder(true,false);
        Long winner=errands.findById(id).orElseThrow().getPerformerId();
        assertThat(holds.findByErrandId(id).orElseThrow().getPerformerId()).isEqualTo(winner);
        assertThat(applications.findAll().stream().filter(a->a.getStatus()==ApplicationStatus.SELECTED)).hasSize(1);
        assertThat(applications.findAll().stream().filter(a->a.getStatus()==ApplicationStatus.REJECTED)).hasSize(1);
    }

    @Test void randomMatchPicksOnlyAnEligibleApplicantAndPersistsTheSelection() throws Exception {
        Long id=create();
        User blocked=user(UserGrade.BRONZE);User withdrawn=user(UserGrade.BRONZE);
        apply(id,blocked);apply(id,withdrawn);var eligible=apply(id,performer);
        blockService.block(owner.getId(),blocked.getId());
        withdrawn.withdraw(clock.instant());users.saveAndFlush(withdrawn);

        mvc.perform(auth(owner,post(path(id)+"/random-match"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.errandId").value(id))
                .andExpect(jsonPath("$.performerId").value(performer.getId()))
                .andExpect(jsonPath("$.nickname").value("회원"))
                .andExpect(jsonPath("$.status").value(Errand.STATUS_IN_PROGRESS))
                .andExpect(jsonPath("$.workflowStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.newlyMatched").value(true));

        var saved=errands.findById(id).orElseThrow();
        assertThat(saved.getPerformerId()).isEqualTo(performer.getId());
        assertThat(saved.getWorkflowStatus()).isEqualTo(Stage.IN_PROGRESS);
        assertThat(holds.findByErrandId(id).orElseThrow().getPerformerId()).isEqualTo(performer.getId());
        assertThat(applications.findById(eligible.id()).orElseThrow().getStatus()).isEqualTo(ApplicationStatus.SELECTED);
        assertThat(applications.findAll().stream().filter(a->a.getStatus()==ApplicationStatus.APPLIED)).isEmpty();

        mvc.perform(auth(owner,post(path(id)+"/random-match"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.performerId").value(performer.getId()))
                .andExpect(jsonPath("$.newlyMatched").value(false));
    }

    @Test void randomMatchWithoutCandidatesKeepsTheErrandMatching() throws Exception {
        Long id=create();
        mvc.perform(auth(owner,post(path(id)+"/random-match"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ERRAND_NO_MATCH_CANDIDATE"));
        User blocked=user(UserGrade.BRONZE);apply(id,blocked);
        blockService.block(blocked.getId(),owner.getId());
        mvc.perform(auth(owner,post(path(id)+"/random-match"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ERRAND_NO_MATCH_CANDIDATE"));
        var saved=errands.findById(id).orElseThrow();
        assertThat(saved.getPerformerId()).isNull();
        assertThat(saved.getStatus()).isEqualTo(Errand.STATUS_MATCHING);
        assertThat(saved.getWorkflowStatus()).isEqualTo(Stage.MATCHING);
        assertThat(holds.findByErrandId(id).orElseThrow().getPerformerId()).isNull();
        assertThat(applications.findAll()).allMatch(a->a.getStatus()==ApplicationStatus.APPLIED);
    }

    @Test void onlyTheRequesterCanRandomMatch() throws Exception {
        Long id=create();apply(id,performer);
        mvc.perform(post(path(id)+"/random-match")).andExpect(status().isUnauthorized());
        for(User notOwner:List.of(performer,other,admin))
            mvc.perform(auth(notOwner,post(path(id)+"/random-match"))).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ERRAND_ACCESS_DENIED"));
        mvc.perform(auth(owner,post(path(Long.MAX_VALUE)+"/random-match"))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ERRAND_NOT_FOUND"));
        assertThat(errands.findById(id).orElseThrow().getPerformerId()).isNull();
        Long matched=selected();
        mvc.perform(auth(other,post(path(matched)+"/random-match"))).andExpect(status().isForbidden());
    }

    @Test void blockCreatedWhileRandomMatchRunsExcludesThatApplicantInsteadOfFailing() throws Exception {
        Long id=create();apply(id,performer);
        var blocking=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            // 다른 트랜잭션이 작성자 계정을 잠근 채 차단을 만드는 동안 무작위 매칭이 시작된다.
            var blocker=pool.submit(()->new TransactionTemplate(transactions).executeWithoutResult(status->{
                users.findByIdForUpdate(owner.getId()).orElseThrow();
                blockService.block(performer.getId(),owner.getId());
                blocking.countDown();
                try{Thread.sleep(500);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            }));
            assertThat(blocking.await(10,TimeUnit.SECONDS)).isTrue();
            var match=pool.submit(()->flow.randomMatch(id,owner.getId()));
            blocker.get(10,TimeUnit.SECONDS);
            // 차단이 확정된 뒤 후보를 고르므로 배정 단계의 403(INTERACTION_BLOCKED)이 아니라 후보 없음이 된다.
            assertThatThrownBy(()->match.get(10,TimeUnit.SECONDS)).hasCauseInstanceOf(BusinessException.class)
                    .cause().extracting(cause->((BusinessException)cause).getErrorCode()).isEqualTo(ErrorCode.ERRAND_NO_MATCH_CANDIDATE);
        }
        var saved=errands.findById(id).orElseThrow();
        assertThat(saved.getPerformerId()).isNull();
        assertThat(saved.getWorkflowStatus()).isEqualTo(Stage.MATCHING);
    }

    @Test void randomMatchOnAMatchedErrandEscalatesAnOverduePendingActionLikeSelect() {
        Long id=selected();
        complete(id);
        clock.advance(Duration.ofHours(48));
        var replay=flow.randomMatch(id,owner.getId());
        assertThat(replay.newlyMatched()).isFalse();
        assertThat(replay.performerId()).isEqualTo(performer.getId());
        assertThat(replay.workflowStatus()).isEqualTo(Stage.UNDER_REVIEW);
        assertThat(errands.findById(id).orElseThrow().getWorkflowStatus()).isEqualTo(Stage.UNDER_REVIEW);
    }

    @Test void simultaneousRandomMatchesAssignExactlyOnePerformer() throws Exception {
        Long id=create();
        User third=user(UserGrade.BRONZE);
        apply(id,performer);apply(id,other);apply(id,third);
        var results=race(6,i->flow.randomMatch(id,owner.getId()));
        assertThat(results.stream().map(RandomMatchResponse::performerId).distinct()).hasSize(1);
        assertThat(results.stream().filter(RandomMatchResponse::newlyMatched)).hasSize(1);
        Long winner=errands.findById(id).orElseThrow().getPerformerId();
        assertThat(results.getFirst().performerId()).isEqualTo(winner);
        assertThat(holds.findByErrandId(id).orElseThrow().getPerformerId()).isEqualTo(winner);
        assertThat(applications.findAll().stream().filter(a->a.getStatus()==ApplicationStatus.SELECTED)).hasSize(1);
        assertThat(applications.findAll().stream().filter(a->a.getStatus()==ApplicationStatus.REJECTED)).hasSize(2);
    }

    @Test void onlyRequesterCanSelectAndOnlyTheSelectedPerformerCanRequestCompletion() throws Exception {
        Long id=create();var app=apply(id,performer);
        mvc.perform(auth(other,post(path(id)+"/applications/"+app.id()+"/select"))).andExpect(status().isForbidden());
        mvc.perform(auth(admin,post(path(id)+"/applications/"+app.id()+"/select"))).andExpect(status().isForbidden());
        flow.select(id,app.id(),owner.getId());
        mvc.perform(auth(performer,post(path(id)+"/applications/"+app.id()+"/withdraw"))).andExpect(status().isConflict());
        for(User notPerformer:List.of(owner,other,admin))
            mvc.perform(json(notPerformer,post(path(id)+"/completion-requests"),requestBody()))
                    .andExpect(status().isForbidden());
        mvc.perform(auth(other,get(path(id)+"/workflow"))).andExpect(status().isForbidden());
    }

    @Test void normalCompletionPaysTheEntireRewardOnlyAfterRequesterConfirmation() throws Exception {
        Long id=selected();var pending=complete(id);Long action=pending.currentAction().id();
        assertThat(pending.workflowStatus()).isEqualTo(Stage.COMPLETION_PENDING);
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);
        assertThat(ledger.balance(performer.getId())).isZero();
        for(User invalid:List.of(performer,other,admin))
            mvc.perform(json(invalid,post(respondPath(id,action)),"{\"decision\":\"AGREE\"}"))
                    .andExpect(status().isForbidden());
        mvc.perform(json(owner,post(respondPath(id,action)),"{\"decision\":\"AGREE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.workflowStatus").value("COMPLETED"));
        mvc.perform(json(owner,post(respondPath(id,action)),"{\"decision\":\"AGREE\"}"))
                .andExpect(status().isOk());
        assertThat(ledger.balance(owner.getId())).isEqualTo(9000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1000);
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.SETTLED);
        assertThat(jdbc.queryForObject("select count(*) from point_transactions where reference_key like ?",Long.class,
                "errand:"+id+":%" )).isEqualTo(2);
        mvc.perform(auth(performer,get("/api/points/me/summary"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.completedErrandCount").value(1)).andExpect(jsonPath("$.pendingRewardPoints").value(0));
    }

    @Test void duplicateAt47HoursAndOpinionsKeepTheOriginalClockAndOneReviewCase() {
        Long id=selected();UUID first=UUID.randomUUID(),alias=UUID.randomUUID();
        var original=flow.requestCompletion(id,performer.getId(),new ActionRequest(first,"완료"));
        Instant at=original.currentAction().requestedAt(),deadline=original.currentAction().deadlineAt();
        clock.advance(Duration.ofHours(47));
        var duplicate=flow.requestCompletion(id,performer.getId(),new ActionRequest(alias,"재전송"));
        assertThat(duplicate.currentAction().requestedAt()).isEqualTo(at);
        assertThat(duplicate.currentAction().deadlineAt()).isEqualTo(deadline);
        assertThat(deadline).isEqualTo(at.plus(Duration.ofHours(48)));
        flow.requestReview(id,original.currentAction().id(),performer.getId(),new ReviewRequest("확인 요청"));
        var review=actions.findById(original.currentAction().id()).orElseThrow().getReviewStartedAt();
        var opinion=new OpinionRequest(UUID.randomUUID(),"추가 자료");
        flow.submitOpinion(id,original.currentAction().id(),performer.getId(),opinion);
        clock.advance(Duration.ofHours(2));
        flow.submitOpinion(id,original.currentAction().id(),performer.getId(),opinion);
        var replay=flow.requestCompletion(id,performer.getId(),new ActionRequest(alias,"늦은 재시도"));
        assertThat(replay.workflowStatus()).isEqualTo(Stage.UNDER_REVIEW);
        assertThat(replay.currentAction().deadlineAt()).isEqualTo(deadline);
        assertThat(replay.currentAction().reviewStartedAt()).isEqualTo(review);
        assertThat(actions.count()).isEqualTo(1);assertThat(opinions.count()).isEqualTo(1);
        assertThat(scanner.scanDue()).isZero();
    }

    @Test void requesterCanCancelBeforeSelectionWithoutIssuingNewPoints() {
        Long id=create();apply(id,performer);UUID key=UUID.randomUUID();
        var request=new ActionRequest(key,"요청 취소");
        var cancelled=flow.requestCancellation(id,owner.getId(),request);
        assertThat(cancelled.workflowStatus()).isEqualTo(Stage.CANCELLED);
        assertThat(cancelled.currentAction().deadlineAt()).isNull();
        assertThat(flow.requestCancellation(id,owner.getId(),request).workflowStatus()).isEqualTo(Stage.CANCELLED);
        assertThat(applications.findAll().getFirst().getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);assertThat(ledger.count()).isEqualTo(1);
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RELEASED);
    }

    @Test void selectedCancellationRequiresTheOtherPartyAndPreservesTheFirstDeadline() {
        Long id=selected();
        var first=flow.requestCancellation(id,owner.getId(),new ActionRequest(UUID.randomUUID(),"취소 요청"));
        clock.advance(Duration.ofHours(47));
        var duplicate=flow.requestCancellation(id,owner.getId(),new ActionRequest(UUID.randomUUID(),"재시도"));
        assertThat(duplicate.currentAction().deadlineAt()).isEqualTo(first.currentAction().deadlineAt());
        denied(()->flow.respond(id,first.currentAction().id(),owner.getId(),new RespondRequest(ResponseDecision.AGREE,null)));
        var result=flow.respond(id,first.currentAction().id(),performer.getId(),new RespondRequest(ResponseDecision.AGREE,null));
        assertThat(result.workflowStatus()).isEqualTo(Stage.CANCELLED);
        flow.respond(id,first.currentAction().id(),performer.getId(),new RespondRequest(ResponseDecision.AGREE,null));
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);assertThat(ledger.balance(performer.getId())).isZero();
        assertThat(ledger.count()).isEqualTo(1);
    }

    @Test void performerCancellationCanBeAgreedByRequester() {
        Long id=selected();var action=flow.requestCancellation(id,performer.getId(),new ActionRequest(UUID.randomUUID(),"수행 불가"));
        assertThat(flow.respond(id,action.currentAction().id(),owner.getId(),new RespondRequest(ResponseDecision.AGREE,null)).workflowStatus())
                .isEqualTo(Stage.CANCELLED);
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);
    }

    @Test void disagreementKeepsFundsAndOnlyAllowsPartiesToSubmitPrivateOpinions() throws Exception {
        Long id=selected();Long action=flow.requestCancellation(id,performer.getId(),new ActionRequest(UUID.randomUUID(),"취소 요청")).currentAction().id();
        flow.respond(id,action,owner.getId(),new RespondRequest(ResponseDecision.DISAGREE,"동의하지 않음"));
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
        mvc.perform(json(owner,post(respondPath(id,action)),"{\"decision\":\"AGREE\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ERRAND_REVIEW_REQUIRED"));
        mvc.perform(json(performer,post(path(id)+"/completion-requests"),requestBody())).andExpect(status().isConflict());
        mvc.perform(json(owner,post(path(id)+"/cancellation-requests"),
                "{\"requestId\":\""+UUID.randomUUID()+"\",\"reason\":\"새 취소 요청\"}"))
                .andExpect(status().isConflict());
        UUID opinion=UUID.randomUUID();String body="{\"requestId\":\""+opinion+"\",\"content\":\"의견\"}";
        String route=path(id)+"/actions/"+action+"/opinions";
        mvc.perform(json(owner,post(route),body)).andExpect(status().isOk());
        mvc.perform(json(owner,post(route),body)).andExpect(status().isOk());
        mvc.perform(json(owner,post(route),body.replace("의견","다른 내용"))).andExpect(status().isConflict());
        for(User forbidden:List.of(other,admin))mvc.perform(json(forbidden,post(route),body)).andExpect(status().isForbidden());
        for(User allowed:List.of(owner,performer,admin))mvc.perform(auth(allowed,get(route))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(auth(other,get(route))).andExpect(status().isForbidden());
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);
    }

    @Test void responseTimeMatchesTheInstantUsedToCheckTheDeadline() {
        Long id = selected();
        var pending = complete(id).currentAction();
        Instant before = pending.deadlineAt().minusNanos(1_000);
        clock.stepAtNextRead(before, pending.deadlineAt());
        var result = flow.respond(id, pending.id(), owner.getId(), new RespondRequest(ResponseDecision.AGREE, null));
        assertThat(result.workflowStatus()).isEqualTo(Stage.COMPLETED);
        assertThat(result.currentAction().respondedAt()).isEqualTo(before);
        assertThat(result.currentAction().resolvedAt()).isEqualTo(before);
        assertThat(actions.findById(pending.id()).orElseThrow().getRespondedAt()).isEqualTo(before);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1000);
    }

    @Test void reviewRequestedJustBeforeTheDeadlineKeepsTheDecisionTime() {
        Long id = selected();
        var pending = flow.requestCancellation(id, owner.getId(), new ActionRequest(UUID.randomUUID(), "취소 요청"))
                .currentAction();
        Instant before = pending.deadlineAt().minusNanos(1_000);
        clock.stepAtNextRead(before, pending.deadlineAt());
        var result = flow.requestReview(id, pending.id(), performer.getId(), new ReviewRequest("조정 요청"));
        assertThat(result.currentAction().reviewCause()).isEqualTo(ReviewCause.DISAGREEMENT);
        assertThat(result.currentAction().reviewStartedAt()).isEqualTo(before);
        assertThat(result.fundingStatus()).isEqualTo(PointHoldState.RESERVED);
    }

    @Test void schedulerEscalatesAtExactly48HoursOnceWithoutSettling() {
        Long id=selected();var original=complete(id);
        clock.advance(Duration.ofHours(48).minusSeconds(1));assertThat(scanner.scanDue()).isZero();
        clock.advance(Duration.ofSeconds(1));assertThat(scanner.scanDue()).isEqualTo(1);
        var record=actions.findById(original.currentAction().id()).orElseThrow();
        assertThat(record.getReviewCause()).isEqualTo(ReviewCause.TIMEOUT);
        assertThat(scanner.scanDue()).isZero();assertThat(actions.count()).isEqualTo(1);
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);assertThat(ledger.balance(performer.getId())).isZero();
        assertThat(record.getDeadlineAt()).isEqualTo(original.currentAction().deadlineAt());
    }

    @Test void lateConfirmationCommitsEscalationEvenWhenReturning409() throws Exception {
        Long id=selected();Long action=complete(id).currentAction().id();
        clock.advance(Duration.ofHours(48));
        mvc.perform(json(owner,post(respondPath(id,action)),"{\"decision\":\"AGREE\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ERRAND_REVIEW_REQUIRED"));
        assertThat(actions.findById(action).orElseThrow().getStatus()).isEqualTo(ActionStatus.ESCALATED);
        assertThat(errands.findById(id).orElseThrow().getWorkflowStatus()).isEqualTo(Stage.UNDER_REVIEW);
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
        assertThat(ledger.balance(performer.getId())).isZero();
    }

    @Test void cancellationTimeoutIsEnforcedOnReadAndCannotBeApprovedByParties() throws Exception {
        Long id=selected();var first=flow.requestCancellation(id,owner.getId(),new ActionRequest(UUID.randomUUID(),"취소 요청"));
        clock.advance(Duration.ofHours(48));
        mvc.perform(auth(performer,get(path(id)+"/workflow"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.workflowStatus").value("UNDER_REVIEW"))
                .andExpect(jsonPath("$.currentAction.reviewCause").value("TIMEOUT"));
        mvc.perform(json(performer,post(respondPath(id,first.currentAction().id())),"{\"decision\":\"AGREE\"}"))
                .andExpect(status().isConflict());
        assertThat(actions.findById(first.currentAction().id()).orElseThrow().getDeadlineAt()).isEqualTo(first.currentAction().deadlineAt());
        assertThat(scanner.scanDue()).isZero();
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
    }

    @Test void administratorDecisionIsFinalAndRepeatedJudgmentPreservesFirstOperatorAndReason() throws Exception {
        Long id=selected();Long action=complete(id).currentAction().id();
        flow.requestReview(id,action,owner.getId(),new ReviewRequest("검토 요청"));
        mvc.perform(json(performer,post("/auth/admin/errand-reviews/"+action+"/resolve"),"{\"decision\":\"COMPLETE\",\"reason\":\"위조\"}"))
                .andExpect(status().isForbidden());
        denied(()->flow.resolveReview(action,performer.getId(),new ResolveRequest(Resolution.COMPLETE,"위조")));
        var first=flow.resolveReview(action,admin.getId(),new ResolveRequest(Resolution.COMPLETE,"검토 후 지급"));
        User secondAdmin=user(UserGrade.ADMIN);
        var replay=flow.resolveReview(action,secondAdmin.getId(),new ResolveRequest(Resolution.COMPLETE,"다른 사유"));
        assertThat(replay.currentAction().resolvedBy()).isEqualTo(admin.getId());
        assertThat(replay.currentAction().resolutionReason()).isEqualTo("검토 후 지급");
        assertThat(replay.currentAction().resolvedAt()).isEqualTo(first.currentAction().resolvedAt());
        conflict(()->flow.resolveReview(action,admin.getId(),new ResolveRequest(Resolution.CANCEL,"반대 판정")));
        mvc.perform(json(owner,post(respondPath(id,action)),"{\"decision\":\"AGREE\"}"))
                .andExpect(status().isConflict());
        assertThat(ledger.balance(owner.getId())).isEqualTo(9000);assertThat(ledger.balance(performer.getId())).isEqualTo(1000);
    }

    @Test void administratorCanReleaseFundsButCannotJudgeTheirOwnCase() throws Exception {
        Long id=selected();Long action=complete(id).currentAction().id();
        flow.requestReview(id,action,performer.getId(),new ReviewRequest("취소 검토"));
        assertThat(flow.resolveReview(action,admin.getId(),new ResolveRequest(Resolution.CANCEL,"취소 판정")).workflowStatus())
                .isEqualTo(Stage.CANCELLED);
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);assertThat(ledger.balance(performer.getId())).isZero();
        Long own=create(admin);var app=apply(own,performer);flow.select(own,app.id(),admin.getId());
        Long ownAction=complete(own).currentAction().id();
        flow.requestReview(own,ownAction,admin.getId(),new ReviewRequest("당사자 의견"));
        assertThat(flow.getWorkflow(own,admin.getId()).permissions().canResolveReview()).isFalse();
        mvc.perform(json(admin,post("/auth/admin/errand-reviews/"+ownAction+"/resolve"),"{\"decision\":\"COMPLETE\",\"reason\":\"본인 판정\"}"))
                .andExpect(status().isForbidden());
    }

    @Test void concurrentRetriesOfTheSameDecisionReturnTheFirstJudgmentAndSettleOnce() throws Exception {
        Long id = selected();
        Long action = complete(id).currentAction().id();
        flow.requestReview(id, action, owner.getId(), new ReviewRequest("검토 요청"));
        var secondAdmin = user(UserGrade.ADMIN);
        String path = "/auth/admin/errand-reviews/" + action + "/resolve";
        var atLock = new CountDownLatch(1);
        var committed = new CountDownLatch(1);
        var retryThread = new AtomicReference<Thread>();
        // Pause after resolving the action's parent ID, just before acquiring the errand lock.
        var delegate = mockingDetails(errands).getMockCreationSettings().getDefaultAnswer();
        doAnswer(call -> {
            if (Thread.currentThread() == retryThread.get()) {
                atLock.countDown();
                assertThat(committed.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return delegate.answer(call);
        }).when(errands).findByIdForUpdate(id);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var retry = pool.submit(() -> {
                retryThread.set(Thread.currentThread());
                return mvc.perform(json(secondAdmin, post(path), """
                        {"decision":"COMPLETE","reason":"다시 확인"}
                        """));
            });
            try {
                assertThat(atLock.await(10, TimeUnit.SECONDS)).isTrue();
                mvc.perform(json(admin, post(path), """
                        {"decision":"COMPLETE","reason":"최초 판정"}
                        """)).andExpect(status().isOk());
            } finally {
                committed.countDown();
            }
            retry.get(10, TimeUnit.SECONDS).andExpect(status().isOk())
                    .andExpect(jsonPath("$.currentAction.resolvedBy").value(admin.getId()))
                    .andExpect(jsonPath("$.currentAction.resolutionReason").value("최초 판정"));
        }
        assertThat(ledger.balance(owner.getId())).isEqualTo(9000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1000);
        assertThat(ledger.count()).isEqualTo(3); // Initial balance and a single debit/credit pair.
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.SETTLED);
    }

    @Test void simultaneousJudgmentsHaveOnlyOneFinancialOutcome() throws Exception {
        Long id=selected();Long action=complete(id).currentAction().id();
        flow.requestReview(id,action,owner.getId(),new ReviewRequest("검토"));
        List<Boolean> results=race(2,i->{
            try{flow.resolveReview(action,admin.getId(),new ResolveRequest(i==0?Resolution.COMPLETE:Resolution.CANCEL,"판정"));return true;}
            catch(BusinessException error){assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ERRAND_STATE_CONFLICT);return false;}
        });
        assertThat(results).containsExactlyInAnyOrder(true,false);
        boolean paid=holds.findByErrandId(id).orElseThrow().getState()==PointHoldState.SETTLED;
        assertThat(ledger.balance(owner.getId())).isEqualTo(paid?9000:10000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(paid?1000:0);
    }

    @Test void timeoutAndRequesterConfirmationRaceCannotPayAfterDeadline() throws Exception {
        Long id=selected();Long action=complete(id).currentAction().id();clock.advance(Duration.ofHours(48));
        race(2,i->{
            if(i==0)scanner.scanDue();
            else assertThatThrownBy(()->flow.respond(id,action,owner.getId(),new RespondRequest(ResponseDecision.AGREE,null)))
                    .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ERRAND_REVIEW_REQUIRED));
            return i;
        });
        assertThat(actions.count()).isEqualTo(1);
        assertThat(actions.findById(action).orElseThrow().getStatus()).isEqualTo(ActionStatus.ESCALATED);
        assertThat(ledger.balance(performer.getId())).isZero();
    }

    @Test void reviewQueueAndPermissionsAreAdministratorOnly() throws Exception {
        Long first=selected();Long action=complete(first).currentAction().id();
        flow.requestReview(first,action,owner.getId(),new ReviewRequest("첫 사건"));
        Long second=selected();complete(second);clock.advance(Duration.ofHours(48));scanner.scanDue();
        mvc.perform(auth(owner,get("/auth/admin/errand-reviews"))).andExpect(status().isForbidden());
        mvc.perform(auth(admin,get("/auth/admin/errand-reviews")).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].actionId").value(action));
        mvc.perform(auth(admin,get("/api/users/me"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.canReviewErrands").value(true));
        mvc.perform(auth(owner,get("/api/users/me"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.canReviewErrands").value(false));
        flow.resolveReview(action,admin.getId(),new ResolveRequest(Resolution.CANCEL,"취소"));
        assertThat(flow.reviews(admin.getId(),0,20).totalElements()).isEqualTo(1);
    }

    @Test void failedSettlementRollsBackResponseAndWorkflowTogether() throws Exception {
        Long id=selected();Long action=complete(id).currentAction().id();
        ledger.saveAndFlush(new PointTransaction(performer,1,"중복 참조 검증",LocalDateTime.now(),"errand:"+id+":credit"));
        mvc.perform(json(owner,post(respondPath(id,action)),"{\"decision\":\"AGREE\"}"))
                .andExpect(status().isInternalServerError());
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1);
        assertThat(actions.findById(action).orElseThrow().getStatus()).isEqualTo(ActionStatus.PENDING);
        assertThat(errands.findById(id).orElseThrow().getWorkflowStatus()).isEqualTo(Stage.COMPLETION_PENDING);
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
    }

    @Test void unreservedLegacyErrandsCannotSelectWithoutActualFunding() throws Exception {
        Long id=errands.saveAndFlush(new Errand(owner.getId(),1L,"이전 글","내용",1000)).getId();
        var app=apply(id,performer);
        mvc.perform(auth(owner,post(path(id)+"/applications/"+app.id()+"/select"))).andExpect(status().isNotFound());
        assertThat(errands.findById(id).orElseThrow().getPerformerId()).isNull();
        assertThat(applications.findById(app.id()).orElseThrow().getStatus()).isEqualTo(ApplicationStatus.APPLIED);
        errandsService.updateErrand(id,owner.getId(),dto());
        assertThat(flow.select(id,app.id(),owner.getId()).workflowStatus()).isEqualTo(Stage.IN_PROGRESS);
    }

    @Test void invalidFieldsPaginationAndCrossErrandReferencesAreRejected() throws Exception {
        Long first=create(),second=create();var app=apply(first,performer);
        mvc.perform(auth(owner,post(path(second)+"/applications/"+app.id()+"/select"))).andExpect(status().isNotFound());
        for(String payload:List.of("{}","{\"requestId\":\"bad\"}","{\"requestId\":\""+UUID.randomUUID()+"\",\"message\":\""+"x".repeat(501)+"\"}"))
            mvc.perform(json(performer,post(path(second)+"/applications"),payload)).andExpect(status().isBadRequest());
        mvc.perform(auth(owner,get(path(first)+"/applications")).param("page","-1")).andExpect(status().isBadRequest());
        mvc.perform(auth(performer,get("/api/errands/me/applications")).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(json(owner,post(path(first)+"/cancellation-requests"),"{\"requestId\":\""+UUID.randomUUID()+"\",\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        Long active=selected();Long action=complete(active).currentAction().id();
        flow.requestReview(active,action,owner.getId(),new ReviewRequest("검토"));
        mvc.perform(json(owner,post(path(active)+"/actions/"+action+"/opinions"),
                "{\"requestId\":\""+UUID.randomUUID()+"\",\"content\":\""+"x".repeat(2001)+"\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(admin,post("/auth/admin/errand-reviews/"+action+"/resolve"),
                "{\"decision\":\"COMPLETE\",\"reason\":\""+"x".repeat(2001)+"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void publishedOpenApiContainsWorkflowSecurityErrorsAndAdministratorRoutes() throws Exception {
        String spec = mvc.perform(auth(admin, get("/v3/api-docs/haazy")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/errands/{id}/completion-requests'].post").exists())
                .andExpect(jsonPath("$.paths['/api/errands/{id}/actions/{actionId}/respond'].post.responses['409'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.paths['/auth/admin/errand-reviews/{actionId}/resolve'].post").exists())
                .andExpect(jsonPath("$.components.schemas.ErrandActionResponse.properties.deadlineAt").exists())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Path output=Path.of("build","api-docs","haazy-errand-flow.json");Files.createDirectories(output.getParent());Files.writeString(output,spec);
    }

    private User user(UserGrade grade){return users.saveAndFlush(User.builder().email(UUID.randomUUID()+"@example.com")
            .name("비공개 이름").nickname("회원").password("unused").grade(grade).build());}
    private Long create(){return errandsService.createErrand(owner.getId(),dto());}
    private Long create(User requester){ledger.saveAndFlush(new PointTransaction(requester,10000,"초기 원장",LocalDateTime.now()));return errandsService.createErrand(requester.getId(),dto());}
    private ErrandDto dto(){var dto=new ErrandDto();ReflectionTestUtils.setField(dto,"categoryId",1L);ReflectionTestUtils.setField(dto,"title","심부름");ReflectionTestUtils.setField(dto,"price",1000);return dto;}
    private ApplicationResponse apply(Long id,User actor){return flow.apply(id,actor.getId(),new ApplicationRequest(UUID.randomUUID(),"신청"));}
    private Long selected(){Long id=create();var app=apply(id,performer);flow.select(id,app.id(),owner.getId());return id;}
    private WorkflowResponse complete(Long id){return flow.requestCompletion(id,performer.getId(),new ActionRequest(UUID.randomUUID(),"완료"));}
    private String path(Long id){return "/api/errands/"+id;}
    private String respondPath(Long id,Long action){return path(id)+"/actions/"+action+"/respond";}
    private String requestBody(){return "{\"requestId\":\""+UUID.randomUUID()+"\"}";}
    private MockHttpServletRequestBuilder auth(User user,MockHttpServletRequestBuilder r){return r.header("Authorization","Bearer "+jwt.createAccessToken(user));}
    private MockHttpServletRequestBuilder json(User user,MockHttpServletRequestBuilder r,String content){return auth(user,r).contentType(MediaType.APPLICATION_JSON).content(content);}
    private void denied(org.assertj.core.api.ThrowableAssert.ThrowingCallable f){assertThatThrownBy(f).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ERRAND_ACCESS_DENIED));}
    private void conflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable f){assertThatThrownBy(f).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ERRAND_STATE_CONFLICT));}
    private <T>List<T> race(int count,IntFunction<T> work)throws Exception{
        var ready=new CountDownLatch(count);var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(count)){
            var futures=IntStream.range(0,count).mapToObj(i->pool.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new IllegalStateException("race not started");return work.apply(i);})).toList();
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();start.countDown();var result=new ArrayList<T>();
            for(var f:futures)result.add(f.get(20,TimeUnit.SECONDS));return result;
        }
    }
}
