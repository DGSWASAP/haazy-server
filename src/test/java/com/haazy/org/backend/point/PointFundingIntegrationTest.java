package com.haazy.org.backend.point;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.doReturn;
import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.errand.service.ErrandService;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.point.repository.SignupPointGrantRepository;
import com.haazy.org.backend.point.repository.WithdrawalPointReceiptRepository;
import com.haazy.org.backend.point.service.AdminPointService;
import com.haazy.org.backend.point.service.ErrandPointHoldService;
import com.haazy.org.backend.point.service.PointSummaryService;
import com.haazy.org.backend.point.service.SignupPointEmailKey;
import com.haazy.org.backend.point.service.SignupPointService;
import com.haazy.org.backend.point.service.WithdrawalPointService;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:point-funding;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000")
@AutoConfigureMockMvc
class PointFundingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired PointTransactionRepository ledger;
    @Autowired ErrandPointHoldRepository holds;
    @Autowired ErrandRepository errands;
    @Autowired CommunityPostRepository posts;
    @Autowired ErrandService errandsService;
    @Autowired ErrandPointHoldService funding;
    @Autowired AdminPointService adminPoints;
    @Autowired SignupPointService signupPoints;
    @Autowired SignupPointGrantRepository grants;
    @Autowired WithdrawalPointService withdrawalPoints;
    @Autowired WithdrawalPointReceiptRepository receipts;
    @MockitoSpyBean Clock clock;
    @Autowired PointSummaryService summaries;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    User owner;
    User performer;
    User other;

    @BeforeEach
    void seed() {
        owner = user(UserGrade.BRONZE);
        performer = user(UserGrade.SILVER);
        other = user(UserGrade.GOLD);
        if (jdbc.queryForObject("select count(*) from categories where id=1", Long.class) == 0) {
            jdbc.update("insert into categories(id,name,type) values(1,'심부름','ERRAND')");
        }
    }

    @Test
    void newEntriesShareSeoulWallTimeAcrossMidnightAndKeepTheClientPageContract() throws Exception {
        var tx = new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        owner = users.saveAndFlush(User.builder().email("signup-" + UUID.randomUUID() + "@dgsw.hs.kr")
                .name("테스트").nickname("테스트").password("unused").grade(UserGrade.BRONZE).build());
        var admin = user(UserGrade.ADMIN);
        doReturn(Instant.parse("2026-12-12T14:59:59.123456789Z")).when(clock).instant();
        tx.executeWithoutResult(status -> signupPoints.awardForVerifiedSignup(owner.getId()));
        var grant = grants.findById(SignupPointEmailKey.of(owner.getEmail())).orElseThrow();
        assertThat(grant.getAwardedAt()).isEqualTo("2026-12-12T23:59:59.123456");

        doReturn(Instant.parse("2026-12-12T15:00:00Z")).when(clock).instant();
        Long errand = create(40);
        funding.assignPerformer(errand, performer.getId());
        funding.settle(errand);
        assertThat(ledger.findByReferenceKey("errand:" + errand + ":credit").orElseThrow().getCreatedAt())
                .isEqualTo("2026-12-13T00:00:00");
        assertThat(ledger.balance(performer.getId())).isEqualTo(40);

        // Same microsecond, so the later ID must come first even across a page boundary.
        UUID key = UUID.randomUUID();
        adminPoints.charge(admin.getId(), owner.getId(), 5, key);
        adminPoints.charge(admin.getId(), owner.getId(), 5, key);
        assertThat(ledger.balance(owner.getId())).isEqualTo(65);
        String path = "/api/points/me/transactions";
        mvc.perform(auth(get(path).param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.content[0].amount").value(5))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-12-13T00:00:00"))
                .andExpect(jsonPath("$.last").value(false));
        mvc.perform(auth(get(path).param("page", "1").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].amount").value(-40))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-12-13T00:00:00"));
        mvc.perform(auth(get(path).param("page", "2").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].amount").value(100))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-12-12T23:59:59.123456"))
                .andExpect(jsonPath("$.last").value(true));

        doReturn(Instant.parse("2026-12-12T15:01:02Z")).when(clock).instant();
        tx.executeWithoutResult(status -> withdrawalPoints.recordForfeiture(owner.getId(), 65));
        var debit = ledger.findByReferenceKey("withdrawal:" + owner.getId()).orElseThrow();
        assertThat(debit.getCreatedAt()).isEqualTo("2026-12-13T00:01:02");
        assertThat(receipts.findById(owner.getId()).orElseThrow().getCreatedAt()).isEqualTo(debit.getCreatedAt());
        assertThat(ledger.balance(owner.getId())).isZero();
    }

    @Test
    void historyReturnsPreviouslyStoredWallTimeUnchanged() throws Exception {
        var recorded = LocalDateTime.parse("2026-08-03T08:10:15");
        ledger.saveAndFlush(new PointTransaction(owner, 10, "이전 적립", recorded));
        mvc.perform(auth(get("/api/points/me/transactions")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-08-03T08:10:15"))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void onlyAdminsCanSearchActiveAccountsByEmailFragment() throws Exception {
        User admin = user(UserGrade.ADMIN);
        String emailFragment = owner.getEmail().substring(3, 24).toUpperCase(java.util.Locale.ROOT);
        mvc.perform(get("/auth/admin/users").param("email", emailFragment))
                .andExpect(status().isUnauthorized());
        mvc.perform(auth(get("/auth/admin/users")).param("email", emailFragment))
                .andExpect(status().isForbidden());
        mvc.perform(get("/auth/admin/users").param("email", emailFragment)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].email").value(owner.getEmail()))
                .andExpect(jsonPath("$[0].name").value(owner.getName()))
                .andExpect(jsonPath("$[0].grade").doesNotExist());
        mvc.perform(get("/auth/admin/users").param("email", "%_")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void adminCreditAddsSpendablePointsOnceAndRejectsChangedReplays() throws Exception {
        User admin = user(UserGrade.ADMIN);
        String path = "/auth/admin/users/" + owner.getId() + "/points";
        String body = """
                {"amount":500,"requestId":"%s"}
                """.formatted(UUID.randomUUID());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(post(path), body)).andExpect(status().isForbidden());
        for (String invalid : List.of("0", "-1", "0.5", "2147483648")) {
            mvc.perform(post(path).header("Authorization", bearer(admin))
                            .contentType(MediaType.APPLICATION_JSON).content(body.replace("500,", invalid + ",")))
                    .andExpect(status().isBadRequest());
        }
        assertThat(ledger.balance(owner.getId())).isZero();

        mvc.perform(post(path).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        mvc.perform(post(path).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        mvc.perform(post(path).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("500,", "501,")))
                .andExpect(status().isConflict());
        mvc.perform(post("/auth/admin/users/" + performer.getId() + "/points")
                        .header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        assertThat(ledger.balance(performer.getId())).isZero();
        mvc.perform(auth(get("/api/points/me/transactions")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].amount").value(500));
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(500);
        create(500);
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isZero();
    }

    @Test
    void simultaneousReplaysCreateOneLedgerEntry() throws Exception {
        User admin = user(UserGrade.ADMIN);
        UUID requestId = UUID.randomUUID();
        race(2, attempt -> {
            adminPoints.charge(admin.getId(), owner.getId(), 500, requestId);
            return null;
        });
        assertThat(ledger.balance(owner.getId())).isEqualTo(500);
    }

    @Test
    void summaryUsesOnlyJwtUserAndReturnsActualZerosForANewAccount() throws Exception {
        credit(other, 99999);
        mvc.perform(auth(get("/api/points/me/summary")).param("userId", other.getId().toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.confirmedBalance").value(0))
                .andExpect(jsonPath("$.reservedPoints").value(0))
                .andExpect(jsonPath("$.availableBalance").value(0))
                .andExpect(jsonPath("$.pendingRewardPoints").value(0))
                .andExpect(jsonPath("$.pendingRewardPointsKnown").value(true))
                .andExpect(jsonPath("$.balanceConsistent").value(true));
        mvc.perform(get("/api/points/me/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/points/me/summary").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registeringAnErrandReservesFundsWithoutCreatingALedgerDebit() throws Exception {
        credit(owner, 5000);
        Long id = create(1200);
        var snapshot = summaries.getSummary(owner.getId());
        assertThat(snapshot.confirmedBalance()).isEqualTo(5000);
        assertThat(snapshot.reservedPoints()).isEqualTo(1200);
        assertThat(snapshot.availableBalance()).isEqualTo(3800);
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
        assertThat(ledger.balance(owner.getId())).isEqualTo(5000);
        mvc.perform(auth(get("/api/users/me"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pointBalance").value(5000));
    }

    @Test
    void insufficientFundsRollBackThePostAndReservationTogether() throws Exception {
        credit(owner, 500);
        mvc.perform(json(post("/api/errands"), body(600))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_POINTS"));
        assertThat(errands.findByRequesterId(owner.getId(), org.springframework.data.domain.PageRequest.of(0,20))).isEmpty();
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isZero();
        assertThat(ledger.balance(owner.getId())).isEqualTo(500);
    }

    @Test
    void zeroRewardNeedsNoCreditAndLargeBalancesAreNotTruncated() throws Exception {
        Long free = create(0);
        funding.assignPerformer(free, performer.getId());
        funding.settle(free);
        assertThat(ledger.balance(owner.getId())).isZero();
        assertThat(ledger.balance(performer.getId())).isZero();
        credit(owner, 3_000_000_000L);
        create(Integer.MAX_VALUE);
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(852_516_353L);
    }

    @Test
    void repeatedReservationPreservesOneHoldAndOriginalTime() throws Exception {
        credit(owner, 5000);
        Long id = create(1000);
        var first = holds.findByErrandId(id).orElseThrow();
        for (int i=0;i<4;i++) funding.reserve(id);
        var repeated = holds.findByErrandId(id).orElseThrow();
        assertThat(repeated.getId()).isEqualTo(first.getId());
        assertThat(repeated.getCreatedAt()).isEqualTo(first.getCreatedAt());
        assertThat(repeated.getUpdatedAt()).isEqualTo(first.getUpdatedAt());
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isEqualTo(1000);
    }

    @Test
    void priceChangesAdjustTheHoldAndRejectedChangesSaveNothing() throws Exception {
        credit(owner, 5000);
        Long first = create(1000);
        create(2000);
        mvc.perform(json(patch("/api/errands/" + first), body(1500))).andExpect(status().isNoContent());
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(1500);
        mvc.perform(json(patch("/api/errands/" + first), body(3001))).andExpect(status().isConflict());
        assertThat(errands.findById(first).orElseThrow().getPrice()).isEqualTo(1500);
        assertThat(holds.findByErrandId(first).orElseThrow().getAmount()).isEqualTo(1500);
        mvc.perform(json(patch("/api/errands/" + first), body(200))).andExpect(status().isNoContent());
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(2800);
        assertThat(ledger.balance(owner.getId())).isEqualTo(5000);
    }

    @Test
    void deletingAnUnstartedPostReleasesTheHoldWithoutMintingARefund() throws Exception {
        credit(owner, 5000);
        Long id = create(1200);
        mvc.perform(auth(delete("/api/errands/" + id))).andExpect(status().isNoContent());
        assertThat(errands.findById(id)).isEmpty();
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RELEASED);
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(5000);
        assertThat(ledger.balance(owner.getId())).isEqualTo(5000);
        mvc.perform(auth(delete("/api/errands/" + id))).andExpect(status().isNotFound());
        assertThat(ledger.balance(owner.getId())).isEqualTo(5000);
    }

    @Test
    void otherMembersCannotEditOrDeleteAReservedPost() throws Exception {
        credit(owner, 5000);
        Long id = create(1200);
        mvc.perform(patch("/api/errands/"+id).header("Authorization", bearer(other))
                        .contentType(MediaType.APPLICATION_JSON).content(body(0)))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/errands/"+id).header("Authorization", bearer(other)))
                .andExpect(status().isForbidden());
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isEqualTo(1200);
    }

    @Test
    void assigningAPerformerCreatesActualPendingRewardsAndCannotBeChanged() throws Exception {
        credit(owner, 5000);
        credit(performer, 200);
        Long id = create(1000);
        funding.assignPerformer(id, performer.getId());
        funding.assignPerformer(id, performer.getId());
        assertThat(summaries.getSummary(performer.getId()).pendingRewardPoints()).isEqualTo(1000);
        assertThat(summaries.getSummary(performer.getId()).availableBalance()).isEqualTo(200);
        expectConflict(() -> funding.assignPerformer(id, other.getId()));
        mvc.perform(auth(delete("/api/errands/"+id))).andExpect(status().isBadRequest());
        assertThat(errands.findById(id).orElseThrow().getPerformerId()).isEqualTo(performer.getId());
    }

    @Test
    void settlementTransfersTheWholeReservedRewardExactlyOnce() throws Exception {
        credit(owner, 5000);
        credit(performer, 200);
        Long id = create(1000);
        funding.assignPerformer(id, performer.getId());
        for(int i=0;i<3;i++) funding.settle(id);
        assertThat(ledger.balance(owner.getId())).isEqualTo(4000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1200);
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isZero();
        assertThat(summaries.getSummary(performer.getId()).pendingRewardPoints()).isZero();
        assertThat(summaries.getSummary(performer.getId()).completedErrandCount()).isEqualTo(1);
        assertThat(errands.findById(id).orElseThrow().getStatus()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("select count(*) from point_transactions where reference_key like ?",Long.class,
                "errand:"+id+":%" )).isEqualTo(2);
        expectConflict(() -> funding.release(id));
    }

    @Test
    void concurrentSettlementsDoNotDuplicateTransfers() throws Exception {
        credit(owner, 5000);
        Long id = create(1000);
        funding.assignPerformer(id, performer.getId());
        race(4,i->{funding.settle(id);return i;});
        assertThat(ledger.balance(owner.getId())).isEqualTo(4000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1000);
    }

    @Test
    void concurrentRegistrationsCannotSpendTheSameAvailablePoints() throws Exception {
        credit(owner, 1000);
        List<Boolean> results = race(2,i->{
            try { errandsService.createErrand(owner.getId(), dto(700)); return true; }
            catch(BusinessException error) {
                assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INSUFFICIENT_POINTS);
                return false;
            }
        });
        assertThat(results).containsExactlyInAnyOrder(true,false);
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isEqualTo(700);
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(300);
    }

    @Test
    void oppositeDirectionSettlementsUseConsistentAccountLockOrdering() throws Exception {
        credit(owner, 500);
        credit(performer, 500);
        Long a = create(100);
        Long b = errandsService.createErrand(performer.getId(), dto(100));
        funding.assignPerformer(a,performer.getId());
        funding.assignPerformer(b,owner.getId());
        race(2,i->{funding.settle(i==0?a:b);return i;});
        assertThat(ledger.balance(owner.getId())).isEqualTo(500);
        assertThat(ledger.balance(performer.getId())).isEqualTo(500);
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isZero();
        assertThat(summaries.getSummary(performer.getId()).reservedPoints()).isZero();
    }

    @Test
    void settlementAndReleaseRaceHasOnlyOneOutcome() throws Exception {
        credit(owner, 5000);
        Long id = create(1000);
        funding.assignPerformer(id,performer.getId());
        List<Boolean> results = race(2,i->{
            try {if(i==0)funding.settle(id);else funding.release(id);return true;}
            catch(BusinessException error) {assertThat(error.getErrorCode()).isEqualTo(ErrorCode.POINT_HOLD_STATE_CONFLICT);return false;}
        });
        assertThat(results).containsExactlyInAnyOrder(true,false);
        PointHoldState state=holds.findByErrandId(id).orElseThrow().getState();
        assertThat(ledger.balance(owner.getId())).isEqualTo(state==PointHoldState.SETTLED?4000:5000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(state==PointHoldState.SETTLED?1000:0);
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isZero();
    }

    @Test
    void outerRollbackRestoresBothLedgersHoldAndErrandState() throws Exception {
        credit(owner,5000);
        Long id=create(1000);
        funding.assignPerformer(id,performer.getId());
        var tx=new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThatThrownBy(()->tx.execute(status->{funding.settle(id);throw new IllegalStateException("rollback fixture");}))
                .isInstanceOf(IllegalStateException.class);
        assertThat(ledger.balance(owner.getId())).isEqualTo(5000);
        assertThat(ledger.balance(performer.getId())).isZero();
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
        assertThat(errands.findById(id).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
        funding.settle(id);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1000);
    }

    @Test
    void failedRecipientCreditCannotLeaveTheRequesterDebited() throws Exception {
        credit(owner,5000);
        Long id=create(1000);
        funding.assignPerformer(id,performer.getId());
        ledger.saveAndFlush(new PointTransaction(performer,1,"중복 참조 검증",LocalDateTime.now(),
                "errand:"+id+":credit"));
        assertThatThrownBy(()->funding.settle(id))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(ledger.balance(owner.getId())).isEqualTo(5000);
        assertThat(ledger.balance(performer.getId())).isEqualTo(1);
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
        assertThat(errands.findById(id).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("select count(*) from point_transactions where reference_key=?",Long.class,
                "errand:"+id+":debit")).isZero();
    }

    @Test
    void concurrentPriceIncreasesCannotOverReserveTheAccount() throws Exception {
        credit(owner,1000);
        Long first=create(200);
        Long second=create(200);
        List<Boolean> results=race(2,i->{
            try {errandsService.updateErrand(i==0?first:second,owner.getId(),dto(700));return true;}
            catch(BusinessException error) {
                assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INSUFFICIENT_POINTS);
                return false;
            }
        });
        assertThat(results).containsExactlyInAnyOrder(true,false);
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isEqualTo(900);
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(100);
    }

    @Test
    void priceOnlyPatchPreservesTextAndKeepsTheReservationAtomic() throws Exception {
        credit(owner, 5000);
        Long id = create(1200);
        Errand original = errands.findById(id).orElseThrow();
        String originalContent = original.getContent();
        String originalTitle = original.getTitle();

        mvc.perform(auth(patch("/api/errands/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\":1800}"))
                .andExpect(status().isNoContent());
        Errand changed = errands.findById(id).orElseThrow();
        assertThat(changed.getContent()).isEqualTo(originalContent);
        assertThat(changed.getTitle()).isEqualTo(originalTitle);
        assertThat(changed.getPrice()).isEqualTo(1800);
        assertThat(holds.findByErrandId(id).orElseThrow().getAmount()).isEqualTo(1800);
        assertThat(summaries.getSummary(owner.getId()).availableBalance()).isEqualTo(3200);

        mvc.perform(auth(patch("/api/errands/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\":6000,\"content\":null}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_POINTS"));
        Errand unchanged = errands.findById(id).orElseThrow();
        assertThat(unchanged.getContent()).isEqualTo(originalContent);
        assertThat(unchanged.getPrice()).isEqualTo(1800);
        assertThat(holds.findByErrandId(id).orElseThrow().getAmount()).isEqualTo(1800);
        assertThat(ledger.balance(owner.getId())).isEqualTo(5000);
    }

    @Test
    void legacyUnfundedAssignmentsAreUnknownRatherThanInventedPendingRewards() throws Exception {
        credit(owner,5000);
        Errand legacy=errands.saveAndFlush(new Errand(owner.getId(),1L,"이전 글","내용",900));
        jdbc.update("update errands set performer_id=?,status='IN_PROGRESS' where id=?",performer.getId(),legacy.getId());
        var sender=summaries.getSummary(owner.getId());
        var recipient=summaries.getSummary(performer.getId());
        assertThat(sender.unfundedRequestedErrandCount()).isEqualTo(1);
        assertThat(sender.reservedPoints()).isZero();
        assertThat(recipient.pendingRewardPointsKnown()).isFalse();
        assertThat(recipient.pendingRewardPoints()).isNull();
        assertThat(recipient.unfundedAssignedErrandCount()).isEqualTo(1);
        mvc.perform(get("/api/points/me/summary").header("Authorization",bearer(performer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pendingRewardPoints").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void editingALegacyUnfundedPostReservesItsActualReward() throws Exception {
        credit(owner,1000);
        Errand legacy=errands.saveAndFlush(new Errand(owner.getId(),1L,"이전 글","내용",900));
        mvc.perform(json(patch("/api/errands/"+legacy.getId()),body(800))).andExpect(status().isNoContent());
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isEqualTo(800);
        assertThat(summaries.getSummary(owner.getId()).unfundedRequestedErrandCount()).isZero();
    }

    @Test
    void inconsistentLegacyBalanceIsNotPresentedAsSpendable() throws Exception {
        credit(owner,5000);
        Long id=create(1000);
        funding.assignPerformer(id,performer.getId());
        credit(owner,-4500);
        var snapshot=summaries.getSummary(owner.getId());
        assertThat(snapshot.confirmedBalance()).isEqualTo(500);
        assertThat(snapshot.availableBalance()).isNull();
        assertThat(snapshot.balanceConsistent()).isFalse();
        expectConflict(()->funding.settle(id));
        assertThat(ledger.balance(performer.getId())).isZero();
    }

    @Test
    void activityAndBalanceUseAllRecordsAndOnlyTheCorrectActivityTypes() throws Exception {
        for(int i=0;i<30;i++)credit(owner,100);
        credit(owner,3_000_000_000L);
        Errand done=errands.saveAndFlush(new Errand(other.getId(),1L,"완료","내용",0));
        jdbc.update("update errands set performer_id=?,status='COMPLETED' where id=?",owner.getId(),done.getId());
        errands.saveAndFlush(new Errand(owner.getId(),1L,"요청만","내용",0));
        CommunityPost mine=posts.saveAndFlush(CommunityPost.builder().authorId(owner.getId()).categoryId(1L).title("내 글").content("내용").build());
        CommunityPost deleted=posts.saveAndFlush(CommunityPost.builder().authorId(owner.getId()).categoryId(1L).title("삭제 글").content("내용").build());
        posts.delete(deleted);
        posts.saveAndFlush(CommunityPost.builder().authorId(other.getId()).categoryId(1L).title("타인 글").content("내용").build());
        jdbc.update("insert into comments(post_id,user_id,content,created_at) values(?,?,?,?)",mine.getId(),owner.getId(),"댓글",LocalDateTime.now());
        mvc.perform(auth(get("/api/points/me/summary")).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmedBalance").value(3_000_003_000L))
                .andExpect(jsonPath("$.completedErrandCount").value(1))
                .andExpect(jsonPath("$.communityPostCount").value(1));
    }

    @Test
    void activeFundingPreventsAdministrativeDeletionOfEitherParticipant() throws Exception {
        credit(owner,5000);
        Long id=create(1000);
        funding.assignPerformer(id,performer.getId());
        String admin=bearer(user(UserGrade.ADMIN));
        for(User target:List.of(owner,performer)) {
            mvc.perform(delete("/auth/admin/users/"+target.getEmail()).header("Authorization",admin))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USER_HAS_RESERVED_POINTS"));
            assertThat(users.findById(target.getId())).isPresent();
        }
    }

    @Test
    void concurrentSummaryReadsCannotSeeHalfOfASettlement() throws Exception {
        credit(owner,5000);
        Long id=create(1000);
        funding.assignPerformer(id,performer.getId());
        race(3,i->{
            if(i==0)funding.settle(id);
            else for(int n=0;n<25;n++) {
                var row=summaries.getSummary(i==1?owner.getId():performer.getId());
                if(i==1)assertThat(row.availableBalance()).isEqualTo(4000);
                else assertThat(row.confirmedBalance()+row.pendingRewardPoints()).isEqualTo(1000);
            }
            return i;
        });
    }

    @Test
    void unsupportedOuterIsolationFailsBeforeChangingFunding() throws Exception {
        credit(owner,5000);
        Long id=create(1000);
        var tx=new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(()->tx.execute(status->{funding.reserve(id);return null;}))
                .isInstanceOf(IllegalStateException.class);
        assertThat(summaries.getSummary(owner.getId()).reservedPoints()).isEqualTo(1000);
    }

    @Test
    void openApiDescribesSummaryAndItsAuthentication() throws Exception {
        String spec=mvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/points/me/summary'].get.responses['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/PointSummaryResponse"))
                .andExpect(jsonPath("$.paths['/api/points/me/summary'].get.responses['401'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.paths['/api/errands'].post.responses['409'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.components.schemas.AdminPointChargeRequest.properties.amount.type")
                        .value("integer"))
                .andExpect(jsonPath("$.paths['/auth/admin/users/{userId}/points'].post.responses['204']").exists())
                .andExpect(jsonPath("$.components.schemas.PointSummaryResponse.properties.pendingRewardPoints.type")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("integer","null")))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Path output=Path.of("build","api-docs","haazy-point-summary.json");
        Files.createDirectories(output.getParent());
        Files.writeString(output,spec);
    }

    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID()+"@example.com").name("테스트")
                .nickname("테스트").password("unused").grade(grade).build());
    }
    private void credit(User user,long amount) {ledger.saveAndFlush(new PointTransaction(user,amount,"테스트 원장",LocalDateTime.now()));}
    private String bearer(User user) {return "Bearer "+jwt.createAccessToken(user);}
    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder r) {return r.header("Authorization",bearer(owner));}
    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder r,String body) {return auth(r).contentType(MediaType.APPLICATION_JSON).content(body);}
    private String body(int price) {return "{\"categoryId\":1,\"title\":\"심부름\",\"content\":\"내용\",\"price\":"+price+"}";}
    private Long create(int price) throws Exception {
        return Long.valueOf(mvc.perform(json(post("/api/errands"),body(price))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }
    private ErrandDto dto(int price) {
        var dto=new ErrandDto();
        ReflectionTestUtils.setField(dto,"categoryId",1L);
        ReflectionTestUtils.setField(dto,"title","심부름");
        ReflectionTestUtils.setField(dto,"price",price);
        return dto;
    }
    private void expectConflict(ThrowingCallable operation) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(BusinessException.class,
                error->assertThat(error.getErrorCode()).isEqualTo(ErrorCode.POINT_HOLD_STATE_CONFLICT));
    }
    private <T> List<T> race(int count,IntFunction<T> operation) throws Exception {
        var ready=new CountDownLatch(count);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(count)) {
            var futures=IntStream.range(0,count).mapToObj(i->pool.submit(()->{
                ready.countDown();
                if(!start.await(10,TimeUnit.SECONDS))throw new IllegalStateException("race not started");
                return operation.apply(i);
            })).toList();
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var results=new java.util.ArrayList<T>();
            for(var future:futures)results.add(future.get(20,TimeUnit.SECONDS));
            return results;
        }
    }
}
