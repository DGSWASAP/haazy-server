package com.haazy.org.backend.errand;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandPhotoDto.Response;
import com.haazy.org.backend.errand.dto.ErrandWorkflowDto.*;
import com.haazy.org.backend.errand.entity.ErrandPhoto;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.*;
import com.haazy.org.backend.errand.repository.ErrandPhotoRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.errand.service.*;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.*;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:errand-photos;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "app.errands.review-scan-enabled=false"})
@AutoConfigureMockMvc
class ErrandPhotoIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ErrandPhotoService photoService;
    @Autowired ErrandService errandService;
    @Autowired ErrandWorkflowService flow;
    @Autowired ErrandRepository errands;
    @Autowired ErrandPointHoldRepository holds;
    @Autowired PointTransactionRepository ledger;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager entityManager;
    @MockitoSpyBean ErrandPhotoRepository photos;
    @MockitoSpyBean ImageProcessor images;
    User owner, other, admin;
    byte[] blue;

    @BeforeEach void seed() throws Exception {
        photos.deleteAll(); holds.deleteAll(); errands.deleteAll(); ledger.deleteAll(); users.deleteAll();
        owner = user(UserGrade.BRONZE); other = user(UserGrade.SILVER); admin = user(UserGrade.ADMIN);
        ledger.saveAndFlush(new PointTransaction(owner, 10000, "테스트 초기 원장", LocalDateTime.now()));
        if (jdbc.queryForObject("select count(*) from categories where id=1", Long.class) == 0)
            jdbc.update("insert into categories(id,name,type) values(1,'심부름','ERRAND')");
        blue = image("PNG", 30, 20, Color.BLUE);
    }

    @Test void uploadReturnsMetadataAndAuthenticatedDownloadReturnsSanitizedJpeg() throws Exception {
        Long id = create(); UUID key = UUID.randomUUID();
        var result = mvc.perform(auth(owner, multipart(path(id)).file(file(image("PNG", 3000, 1500, Color.BLUE)))
                        .param("requestId", key.toString())))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.requestId").value(key.toString()))
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.width").value(2048)).andExpect(jsonPath("$.height").value(1024))
                .andExpect(jsonPath("$.imageBytes").doesNotExist()).andExpect(jsonPath("$.imageHash").doesNotExist())
                .andReturn().getResponse();
        String url = JsonPath.read(result.getContentAsString(), "$.url");
        assertThat(result.getHeader("Location")).isEqualTo(url);
        byte[] bytes = mvc.perform(auth(other, get(url))).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("errand-" + id)))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes).startsWith((byte) 0xff, (byte) 0xd8);
        assertThat(ImageIO.read(new ByteArrayInputStream(bytes)).getWidth()).isEqualTo(2048);
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RESERVED);
    }

    @Test void listSearchOwnHistoryAndPublicProfileShareOrderedMetadataWithOneQueryPerPage() throws Exception {
        Long first = create();
        var a = upload(first, UUID.randomUUID()); var b = upload(first, UUID.randomUUID());
        Long second = create();
        for (String url : List.of("/api/errands", "/api/errands?keyword=심부름&categoryId=1", "/api/errands/me", "/api/errands/me/history")) {
            clearInvocations(photos);
            mvc.perform(auth(owner, get(url))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(second))
                    .andExpect(jsonPath("$.content[0].photos").isEmpty())
                    .andExpect(jsonPath("$.content[1].photos[0].id").value(a.id()))
                    .andExpect(jsonPath("$.content[1].photos[1].id").value(b.id()))
                    .andExpect(jsonPath("$.content[1].photos[0].imageBytes").doesNotExist());
            verify(photos).findMetadataForErrands(argThat(ids -> ids.size() == 2 && ids.containsAll(List.of(first, second))));
        }
        mvc.perform(auth(other, get("/api/errands/" + first))).andExpect(status().isOk())
                .andExpect(jsonPath("$.photos[0].url").value(a.url()));
        clearInvocations(photos);
        mvc.perform(auth(other, get("/api/users/" + owner.getId() + "/profile")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recruitingErrands.content[0].photos").isEmpty())
                .andExpect(jsonPath("$.recruitingErrands.content[1].photos[0].id").value(a.id()))
                .andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.name").doesNotExist());
        verify(photos).findMetadataForErrands(argThat(ids -> ids.size() == 2));
        clearInvocations(photos);
        mvc.perform(auth(owner, get("/api/errands?keyword=no-matches"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        verify(photos, never()).findMetadataForErrands(any());
    }

    @Test void onlyTheRequesterMayWriteAndAuthenticationIsRequiredToRead() throws Exception {
        Long id = create(); var photo = upload(id, UUID.randomUUID());
        mvc.perform(get(photo.url())).andExpect(status().isUnauthorized());
        mvc.perform(multipart(path(id)).file(file(blue)).param("requestId", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(photo.url())).andExpect(status().isUnauthorized());
        clearInvocations(images);
        for (User notAuthor : List.of(other, admin)) {
            mvc.perform(auth(notAuthor, multipart(path(id)).file(file(new byte[]{1}))
                            .param("requestId", UUID.randomUUID().toString())))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ERRAND_ACCESS_DENIED"));
            mvc.perform(auth(notAuthor, delete(photo.url()))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(images);
        assertThat(photos.countByErrand_IdAndDeletedAtIsNull(id)).isEqualTo(1);
    }

    @Test void missingParentsAndCrossErrandPhotoIdsAreNotExposed() throws Exception {
        Long first = create(), second = create(); var photo = upload(first, UUID.randomUUID());
        for (String url : List.of(path(second) + "/" + photo.id(), path(first) + "/99999999")) {
            mvc.perform(auth(owner, get(url))).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ERRAND_PHOTO_NOT_FOUND"));
            mvc.perform(auth(owner, delete(url))).andExpect(status().isNotFound());
        }
        mvc.perform(auth(owner, multipart(path(99999999L)).file(file(blue))
                        .param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ERRAND_NOT_FOUND"));
        assertThat(photos.count()).isEqualTo(1);
    }

    @Test void invalidImagesMissingFieldsAndOversizeRequestsLeaveNoPhotoRows() throws Exception {
        Long id = create();
        for (byte[] bytes : List.of(new byte[0], new byte[]{1, 2, 3}, image("GIF", 10, 10, Color.BLUE))) {
            mvc.perform(auth(owner, multipart(path(id)).file(file(bytes)).param("requestId", UUID.randomUUID().toString())))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        }
        mvc.perform(auth(owner, multipart(path(id)).file(file(new byte[(int) ImageProcessor.MAX_BYTES + 1]))
                        .param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
        mvc.perform(auth(owner, multipart(path(id)).file(file(blue)))).andExpect(status().isBadRequest());
        mvc.perform(auth(owner, multipart(path(id)).file(file(blue)).param("requestId", "bad")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(auth(owner, multipart(path(id)).param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isBadRequest());
        mvc.perform(auth(owner, post(path(id))).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        assertThat(photos.count()).isZero();
        mvc.perform(auth(owner, get("/api/errands/" + id))).andExpect(jsonPath("$.photos").isEmpty());
    }

    @Test void concurrentRetriesReturnOnePhotoAndDifferentContentForTheSameKeyIsRejected() throws Exception {
        Long id = create(); UUID key = UUID.randomUUID();
        var results = race(4, i -> upload(id, key));
        assertThat(results.stream().map(Response::id).distinct()).hasSize(1);
        assertThat(photos.countByErrand_Id(id)).isEqualTo(1);
        mvc.perform(auth(owner, multipart(path(id)).file(file(image("PNG", 30, 20, Color.RED)))
                        .param("requestId", key.toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ERRAND_PHOTO_REQUEST_CONFLICT"));
    }

    @Test void concurrentNewUploadsCannotExceedTheFivePhotoLimit() throws Exception {
        Long id = create();
        for (int i = 0; i < 4; i++) upload(id, UUID.randomUUID());
        List<Boolean> results = race(3, i -> {
            try { upload(id, UUID.randomUUID()); return true; }
            catch (BusinessException error) {
                assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ERRAND_PHOTO_LIMIT_EXCEEDED); return false;
            }
        });
        assertThat(results).containsExactlyInAnyOrder(true, false, false);
        assertThat(photos.countByErrand_IdAndDeletedAtIsNull(id)).isEqualTo(5);
        mvc.perform(auth(owner, multipart(path(id)).file(file(blue)).param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ERRAND_PHOTO_LIMIT_EXCEEDED"));
    }

    @Test void deletionRemovesBytesFreesASlotAndPreventsDelayedRetriesFromRestoringThePhoto() throws Exception {
        Long id = create(); UUID key = UUID.randomUUID(); var photo = upload(id, key);
        for (int i = 0; i < 4; i++) upload(id, UUID.randomUUID());
        for (int i = 0; i < 2; i++) mvc.perform(auth(owner, delete(photo.url()))).andExpect(status().isNoContent());
        ErrandPhoto deleted = photos.findById(photo.id()).orElseThrow();
        assertThat(deleted.getImageBytes()).isNull(); assertThat(deleted.getDeletedAt()).isNotNull();
        mvc.perform(auth(owner, get(photo.url()))).andExpect(status().isNotFound());
        mvc.perform(auth(owner, multipart(path(id)).file(file(blue)).param("requestId", key.toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ERRAND_PHOTO_REQUEST_CONFLICT"));
        upload(id, UUID.randomUUID());
        assertThat(errandService.getErrand(id).photos()).hasSize(5).noneMatch(p -> p.id().equals(photo.id()));
        assertThat(photos.countByErrand_Id(id)).isEqualTo(6);
    }

    @ParameterizedTest
    @EnumSource(value = Stage.class, names = "MATCHING", mode = EnumSource.Mode.EXCLUDE)
    void selectedAndClosedErrandsKeepPhotosReadOnlyButAllowHarmlessRetries(Stage stage) throws Exception {
        Long id = create(); UUID key = UUID.randomUUID(); var active = upload(id, key);
        var deleted = upload(id, UUID.randomUUID()); photoService.delete(id, deleted.id(), owner.getId());
        transition(id, stage);
        long transactions = ledger.count(), balance = ledger.balance(owner.getId());
        mvc.perform(auth(owner, multipart(path(id)).file(file(blue)).param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ERRAND_NOT_EDITABLE"));
        mvc.perform(auth(owner, delete(active.url()))).andExpect(status().isBadRequest());
        mvc.perform(auth(owner, multipart(path(id)).file(file(blue)).param("requestId", key.toString())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(active.id()));
        mvc.perform(auth(owner, delete(deleted.url()))).andExpect(status().isNoContent());
        mvc.perform(auth(other, get(active.url()))).andExpect(status().isOk());
        assertThat(photos.countByErrand_IdAndDeletedAtIsNull(id)).isEqualTo(1);
        assertThat(ledger.count()).isEqualTo(transactions); assertThat(ledger.balance(owner.getId())).isEqualTo(balance);
    }

    @Test void databaseFailureRollsBackImageMetadataAndRetryKeyTogether() {
        Long id = create(); UUID key = UUID.randomUUID();
        doAnswer(invocation -> {
            entityManager.persist(invocation.getArgument(0));
            entityManager.flush();
            throw new IllegalStateException("test storage failure after flush");
        }).when(photos).saveAndFlush(any(ErrandPhoto.class));
        try {
            assertThatThrownBy(() -> upload(id, key)).isInstanceOf(IllegalStateException.class);
            assertThat(photos.countByErrand_Id(id)).isZero();
            assertThat(photos.findByErrand_IdAndRequestId(id, key.toString())).isEmpty();
        } finally { reset(photos); }
        assertThat(upload(id, key).id()).isNotNull();
        assertThat(photos.countByErrand_Id(id)).isEqualTo(1);
    }

    @Test void selectionDuringImageDecodingIsNotBlockedAndPreventsALateUpload() throws Exception {
        Long id = create(); var app = flow.apply(id, other.getId(), new ApplicationRequest(UUID.randomUUID(), "신청"));
        var decoding = new CountDownLatch(1); var resume = new CountDownLatch(1);
        pauseDecoding(decoding, resume);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var upload = pool.submit(() -> uploadOutcome(id));
            try {
                assertThat(decoding.await(10, TimeUnit.SECONDS)).isTrue();
                flow.select(id, app.id(), owner.getId());
            } finally { resume.countDown(); }
            assertThat(upload.get(10, TimeUnit.SECONDS)).isEqualTo(ErrorCode.ERRAND_NOT_EDITABLE);
        }
        assertThat(photos.countByErrand_Id(id)).isZero();
        assertThat(holds.findByErrandId(id).orElseThrow().getPerformerId()).isEqualTo(other.getId());
    }

    @Test void deletionDuringImageDecodingCannotLeaveOrphanedDataOrRecreateThePost() throws Exception {
        Long id = create(); upload(id, UUID.randomUUID());
        var decoding = new CountDownLatch(1); var resume = new CountDownLatch(1);
        pauseDecoding(decoding, resume);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var upload = pool.submit(() -> uploadOutcome(id));
            try {
                assertThat(decoding.await(10, TimeUnit.SECONDS)).isTrue();
                errandService.deleteErrand(id, owner.getId());
            } finally { resume.countDown(); }
            assertThat(upload.get(10, TimeUnit.SECONDS)).isEqualTo(ErrorCode.ERRAND_NOT_FOUND);
        }
        assertThat(errands.findById(id)).isEmpty(); assertThat(photos.countByErrand_Id(id)).isZero();
        assertThat(holds.findByErrandId(id).orElseThrow().getState()).isEqualTo(PointHoldState.RELEASED);
        assertThat(ledger.balance(owner.getId())).isEqualTo(10000);
    }

    @Test void openApiDescribesMultipartSecurityErrorsMetadataAndJpegDownloads() throws Exception {
        String spec = mvc.perform(auth(admin, get("/v3/api-docs/haazy")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/errands/{errandId}/photos'].post.requestBody.content['multipart/form-data'].schema['$ref']")
                        .value("#/components/schemas/ErrandPhotoUploadRequest"))
                .andExpect(jsonPath("$.paths['/api/errands/{errandId}/photos'].post.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/api/errands/{errandId}/photos'].post.responses['409'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.paths['/api/errands/{errandId}/photos'].post.responses['413']").exists())
                .andExpect(jsonPath("$.paths['/api/errands/{errandId}/photos/{photoId}'].get.responses['200'].content['image/jpeg']").exists())
                .andExpect(jsonPath("$.components.schemas.ErrandListResponseDto.properties.photos").exists())
                .andExpect(jsonPath("$.components.schemas.PublicProfileRecruitingErrand.properties.photos").exists())
                .andExpect(jsonPath("$.paths['/api/errands/{errandId}'].get.responses['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ErrandListResponseDto"))
                .andExpect(jsonPath("$.paths['/api/errands'].get.responses['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/PageErrandListResponseDto"))
                .andExpect(jsonPath("$.paths['/api/errands/me'].get.responses['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/PageErrandListResponseDto"))
                .andExpect(jsonPath("$.paths['/api/errands/me/history'].get.responses['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/PageErrandListResponseDto"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Path output = Path.of("build/api-docs/haazy-errand-photos.json");
        Files.createDirectories(output.getParent()); Files.writeString(output, spec);
    }

    private void transition(Long id, Stage stage) {
        if (stage == Stage.CANCELLED) {
            flow.requestCancellation(id, owner.getId(), new ActionRequest(UUID.randomUUID(), "취소")); return;
        }
        var app = flow.apply(id, other.getId(), new ApplicationRequest(UUID.randomUUID(), "신청"));
        flow.select(id, app.id(), owner.getId());
        if (stage == Stage.IN_PROGRESS) return;
        if (stage == Stage.CANCELLATION_PENDING) {
            flow.requestCancellation(id, owner.getId(), new ActionRequest(UUID.randomUUID(), "취소")); return;
        }
        var pending = flow.requestCompletion(id, other.getId(), new ActionRequest(UUID.randomUUID(), "완료"));
        if (stage == Stage.UNDER_REVIEW)
            flow.requestReview(id, pending.currentAction().id(), owner.getId(), new ReviewRequest("검토"));
        if (stage == Stage.COMPLETED)
            flow.respond(id, pending.currentAction().id(), owner.getId(), new RespondRequest(ResponseDecision.AGREE, "확인"));
    }
    private void pauseDecoding(CountDownLatch entered, CountDownLatch resume) {
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            entered.countDown();
            if (!resume.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("decode not resumed");
            return invocation.callRealMethod();
        }).when(images).prepare(any(), eq(2048));
    }
    private ErrorCode uploadOutcome(Long id) {
        try { upload(id, UUID.randomUUID()); return null; }
        catch (BusinessException error) { return error.getErrorCode(); }
    }
    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com").name("비공개")
                .nickname("회원").password("unused").grade(grade).build());
    }
    private Long create() {
        var dto = new ErrandDto(); ReflectionTestUtils.setField(dto, "categoryId", 1L);
        ReflectionTestUtils.setField(dto, "title", "심부름"); ReflectionTestUtils.setField(dto, "price", 1000);
        return errandService.createErrand(owner.getId(), dto);
    }
    private String path(Long id) { return "/api/errands/" + id + "/photos"; }
    private Response upload(Long id, UUID key) { return photoService.upload(id, owner.getId(), key, file(blue)); }
    private MockMultipartFile file(byte[] bytes) { return new MockMultipartFile("image", "../../image.txt", "text/plain", bytes); }
    private <T extends AbstractMockHttpServletRequestBuilder<T>> T auth(User actor, T request) {
        return request.header("Authorization", "Bearer " + jwt.createAccessToken(actor));
    }
    private byte[] image(String format, int width, int height, Color color) throws Exception {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        try (var output = new ByteArrayOutputStream()) {
            var graphics = image.createGraphics(); graphics.setColor(color);
            graphics.fillRect(0, 0, width, height); graphics.dispose();
            assertThat(ImageIO.write(image, format, output)).isTrue(); return output.toByteArray();
        } finally { image.flush(); }
    }
    private <T> List<T> race(int count, IntFunction<T> action) throws Exception {
        var ready = new CountDownLatch(count); var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(count)) {
            var futures = IntStream.range(0, count).mapToObj(i -> pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("race not started");
                return action.apply(i);
            })).toList();
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); start.countDown();
            var results = new ArrayList<T>();
            for (var future : futures) results.add(future.get(15, TimeUnit.SECONDS));
            return results;
        } finally { start.countDown(); }
    }
}
