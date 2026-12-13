package com.haazy.org.backend.lost.controller;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor;
import com.haazy.org.backend.lost.dto.LostItemDto;
import com.haazy.org.backend.lost.dto.LostItemPhotoDto;
import com.haazy.org.backend.lost.entity.LostItemStatus;
import com.haazy.org.backend.lost.entity.LostItemType;
import com.haazy.org.backend.lost.repository.LostItemPhotoRepository;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.lost.service.LostItemPhotoService;
import com.haazy.org.backend.lost.service.LostItemService;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:lost-item-lifecycle;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000")
@AutoConfigureMockMvc
class LostItemLifecycleIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired LostItemRepository items;
    @Autowired LostItemPhotoRepository photos;
    @Autowired LostItemService itemService;
    @Autowired LostItemPhotoService photoService;
    @Autowired PointTransactionRepository points;

    User owner;
    User other;
    String token;
    String otherToken;
    String adminToken;

    @BeforeEach
    void seed() {
        photos.deleteAll();
        items.deleteAll();
        owner = user(UserGrade.BRONZE);
        other = user(UserGrade.SILVER);
        token = bearer(owner);
        otherToken = bearer(other);
        adminToken = bearer(user(UserGrade.ADMIN));
        if (jdbc.queryForObject("select count(*) from categories where id = 1", Long.class) == 0) {
            jdbc.update("insert into categories(id, name, type) values(1, '전자기기', 'LOST')");
        }
    }

    @ParameterizedTest
    @EnumSource(LostItemType.class)
    void authorCompletesLostAndFoundItemsWithoutPayingPointsAndRetriesKeepOriginalTime(LostItemType type) throws Exception {
        Long itemId = create(type);
        String result = mvc.perform(auth(patch(item(itemId) + "/complete")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.statusLabel").value(type == LostItemType.LOST ? "찾았어요" : "반환 완료"))
                .andExpect(jsonPath("$.completedAt").isString())
                .andExpect(jsonPath("$.photos").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String completedAt = JsonPath.read(result, "$.completedAt");
        String updatedAt = JsonPath.read(result, "$.updatedAt");

        mvc.perform(auth(patch(item(itemId) + "/complete")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedAt").value(completedAt))
                .andExpect(jsonPath("$.updatedAt").value(updatedAt));
        assertThat(items.findById(itemId).orElseThrow().getStatus()).isEqualTo(LostItemStatus.COMPLETED);
        assertThat(points.balance(owner.getId())).isZero();
        assertThat(points.balance(other.getId())).isZero();
        assertThat(points.count()).isZero();
    }

    @Test
    void completionRequiresAuthorEvenForAdministratorsAndNeverTrustsSubmittedAuthorId() throws Exception {
        Long itemId = create(LostItemType.LOST);
        mvc.perform(patch(item(itemId) + "/complete")).andExpect(status().isUnauthorized());
        for (String unauthorized : List.of(otherToken, adminToken)) {
            mvc.perform(patch(item(itemId) + "/complete").header("Authorization", unauthorized)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"authorId\":" + owner.getId() + "}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("LOST_ITEM_ACCESS_DENIED"));
        }
        mvc.perform(auth(patch(item(Long.MAX_VALUE) + "/complete")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LOST_ITEM_NOT_FOUND"));
        assertThat(items.findById(itemId).orElseThrow().getStatus()).isEqualTo(LostItemStatus.SEARCHING);
    }

    @Test
    void closedItemCannotCompleteButMatchedItemCan() throws Exception {
        Long itemId = create(LostItemType.FOUND);
        jdbc.update("update lost_items set status = 'CLOSED' where id = ?", itemId);
        mvc.perform(auth(patch(item(itemId) + "/complete")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOST_ITEM_STATE_CONFLICT"));
        assertThat(items.findById(itemId).orElseThrow().getCompletedAt()).isNull();
        jdbc.update("update lost_items set status = 'MATCHED' where id = ?", itemId);
        mvc.perform(auth(patch(item(itemId) + "/complete"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void completedItemCannotChangeTypeOrReopenButItsDescriptionCanBeCorrected() throws Exception {
        Long itemId = create(LostItemType.LOST);
        mvc.perform(auth(patch(item(itemId) + "/complete"))).andExpect(status().isOk());
        mvc.perform(auth(patch(item(itemId))).contentType(MediaType.APPLICATION_JSON).content(body(LostItemType.FOUND)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOST_ITEM_STATE_CONFLICT"));
        mvc.perform(auth(patch(item(itemId))).contentType(MediaType.APPLICATION_JSON).content(body(LostItemType.LOST)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.statusLabel").value("찾았어요"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void editsReplaceTimeAndClearItOnOmissionOrNull(boolean omitFields) throws Exception {
        Long id = create(LostItemType.LOST);
        ObjectNode fields = json.readValue(body(LostItemType.LOST), ObjectNode.class);
        String time = "11:20:30";
        fields.put("occurredTime", time).put("characteristics", "  은색 단추  ");
        mvc.perform(auth(patch(item(id))).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(fields)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.occurredTime").value(time))
                .andExpect(jsonPath("$.characteristics").value("은색 단추"));
        mvc.perform(auth(get(item(id)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.occurredTime").value(time));

        if (omitFields) {
            fields.remove("occurredTime");
            fields.remove("characteristics");
        } else {
            fields.putNull("occurredTime").put("characteristics", "  ");
        }
        mvc.perform(auth(patch(item(id))).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(fields)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.occurredTime").doesNotExist());
        mvc.perform(auth(get(item(id)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.occurredTime").doesNotExist())
                .andExpect(jsonPath("$.characteristics").doesNotExist());
    }

    @Test
    void concurrentCompletionHasOneCompletionTimestamp() throws Exception {
        Long itemId = create(LostItemType.LOST);
        List<LostItemDto.Response> results = race(4, index -> itemService.complete(itemId, owner.getId()));
        assertThat(results.stream().map(LostItemDto.Response::completedAt).distinct()).hasSize(1);
        assertThat(results).allMatch(result -> result.status() == LostItemStatus.COMPLETED);
        assertThat(points.count()).isZero();
    }

    @Test
    void attachesNormalizedPhotoAndExposesOnlyMetadataInPostResponses() throws Exception {
        Long itemId = create(LostItemType.LOST);
        byte[] original = image("PNG", 2400, 1200, Color.BLUE);
        Long photoId = upload(itemId, UUID.randomUUID(), original);

        mvc.perform(auth(get(item(itemId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.photos.length()").value(1))
                .andExpect(jsonPath("$.photos[0].id").value(photoId))
                .andExpect(jsonPath("$.photos[0].contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.photos[0].width").value(2048))
                .andExpect(jsonPath("$.photos[0].height").value(1024))
                .andExpect(jsonPath("$.photos[0].imageBytes").doesNotExist())
                .andExpect(jsonPath("$.photos[0].imageHash").doesNotExist());
        mvc.perform(auth(get("/lost/items")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].photos[0].id").value(photoId));

        byte[] stored = mvc.perform(get(photo(itemId, photoId)).header("Authorization", otherToken))
                .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(stored).isNotEqualTo(original);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(stored));
        assertThat(decoded.getWidth()).isEqualTo(2048);
        assertThat(decoded.getHeight()).isEqualTo(1024);
        decoded.flush();
    }

    @Test
    void photosRequireAuthenticationAndOnlyAuthorCanUploadOrDelete() throws Exception {
        Long itemId = create(LostItemType.FOUND);
        byte[] image = smallImage();
        mvc.perform(multipart(item(itemId) + "/photos").file(file(image)).param("requestId", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
        Long photoId = upload(itemId, UUID.randomUUID(), image);
        mvc.perform(get(photo(itemId, photoId))).andExpect(status().isUnauthorized());
        mvc.perform(delete(photo(itemId, photoId))).andExpect(status().isUnauthorized());
        for (String unauthorized : List.of(otherToken, adminToken)) {
            mvc.perform(multipart(item(itemId) + "/photos").file(file(image))
                            .param("requestId", UUID.randomUUID().toString()).header("Authorization", unauthorized))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LOST_ITEM_ACCESS_DENIED"));
            mvc.perform(delete(photo(itemId, photoId)).header("Authorization", unauthorized))
                    .andExpect(status().isForbidden());
        }
        assertThat(photos.countByLostItem_IdAndDeletedAtIsNull(itemId)).isEqualTo(1);
    }

    @Test
    void retryKeepsTheSamePhotoAndDifferentContentForTheSameRequestIsRejected() throws Exception {
        Long itemId = create(LostItemType.LOST);
        UUID requestId = UUID.randomUUID();
        byte[] image = smallImage();
        Long first = upload(itemId, requestId, image);
        Long second = upload(itemId, requestId, image);
        assertThat(second).isEqualTo(first);
        mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(image("PNG", 20, 20, Color.RED)))
                        .param("requestId", requestId.toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOST_PHOTO_REQUEST_CONFLICT"));
        assertThat(photos.countByLostItem_Id(itemId)).isEqualTo(1);
    }

    @Test
    void deletionRemovesBytesAndDelayedUploadRetryCannotRestoreThePhoto() throws Exception {
        Long itemId = create(LostItemType.LOST);
        UUID requestId = UUID.randomUUID();
        byte[] image = smallImage();
        Long photoId = upload(itemId, requestId, image);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(auth(delete(photo(itemId, photoId)))).andExpect(status().isNoContent());
        }
        mvc.perform(auth(get(photo(itemId, photoId)))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LOST_PHOTO_NOT_FOUND"));
        mvc.perform(auth(get(item(itemId)))).andExpect(status().isOk()).andExpect(jsonPath("$.photos").isEmpty());
        var deleted = photos.findById(photoId).orElseThrow();
        assertThat(deleted.getImageBytes()).isNull();
        assertThat(deleted.getDeletedAt()).isNotNull();
        mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(image)).param("requestId", requestId.toString())))
                .andExpect(status().isConflict());
        upload(itemId, UUID.randomUUID(), image);
        assertThat(photos.countByLostItem_IdAndDeletedAtIsNull(itemId)).isEqualTo(1);
    }

    @Test
    void photoCannotBeReadOrDeletedThroughAnotherPostsUrl() throws Exception {
        Long first = create(LostItemType.LOST);
        Long second = create(LostItemType.FOUND);
        Long photoId = upload(first, UUID.randomUUID(), smallImage());
        mvc.perform(auth(get(photo(second, photoId)))).andExpect(status().isNotFound());
        mvc.perform(auth(delete(photo(second, photoId)))).andExpect(status().isNotFound());
        mvc.perform(auth(get(photo(first, photoId)))).andExpect(status().isOk());
    }

    @Test
    void deletingPostDeletesItsPhotosAndRetryRecordsInTheSameDatabase() throws Exception {
        Long itemId = create(LostItemType.LOST);
        Long photoId = upload(itemId, UUID.randomUUID(), smallImage());
        Long deleted = upload(itemId, UUID.randomUUID(), smallImage());
        mvc.perform(auth(delete(photo(itemId, deleted)))).andExpect(status().isNoContent());
        mvc.perform(auth(delete(item(itemId)))).andExpect(status().isNoContent());
        assertThat(photos.countByLostItem_Id(itemId)).isZero();
        mvc.perform(auth(get(photo(itemId, photoId)))).andExpect(status().isNotFound());
    }

    @Test
    void invalidEmptyUnsupportedOrOversizedImagesNeverLeavePhotoRows() throws Exception {
        Long itemId = create(LostItemType.LOST);
        for (byte[] bad : List.of(new byte[0], "<svg>not a JPEG</svg>".getBytes(StandardCharsets.UTF_8),
                image("GIF", 2, 2, Color.BLUE))) {
            mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(bad))
                            .param("requestId", UUID.randomUUID().toString())))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        }
        mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(new byte[(int) ImageProcessor.MAX_BYTES + 1]))
                        .param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
        assertThat(photos.countByLostItem_Id(itemId)).isZero();
    }

    @Test
    void missingOrMalformedUploadFieldsAreClientErrors() throws Exception {
        Long itemId = create(LostItemType.LOST);
        mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(smallImage()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(smallImage())).param("requestId", "bad-uuid")))
                .andExpect(status().isBadRequest());
        mvc.perform(auth(multipart(item(itemId) + "/photos").param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isBadRequest());
        mvc.perform(auth(post(item(itemId) + "/photos")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
        mvc.perform(auth(multipart(item(Long.MAX_VALUE) + "/photos").file(file(smallImage()))
                        .param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isNotFound());
    }

    @Test
    void fivePhotoLimitStillAllowsReplayAndDeletionFreesASlot() throws Exception {
        Long itemId = create(LostItemType.LOST);
        byte[] image = smallImage();
        UUID firstRequest = UUID.randomUUID();
        Long first = upload(itemId, firstRequest, image);
        for (int index = 1; index < 5; index++) upload(itemId, UUID.randomUUID(), image);
        assertThat(upload(itemId, firstRequest, image)).isEqualTo(first);
        mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(image))
                        .param("requestId", UUID.randomUUID().toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOST_PHOTO_LIMIT_EXCEEDED"));
        mvc.perform(auth(delete(photo(itemId, first)))).andExpect(status().isNoContent());
        upload(itemId, UUID.randomUUID(), image);
        assertThat(photos.countByLostItem_IdAndDeletedAtIsNull(itemId)).isEqualTo(5);
    }

    @Test
    void simultaneousRetriesCreateOnlyOnePhoto() throws Exception {
        Long itemId = create(LostItemType.LOST);
        UUID requestId = UUID.randomUUID();
        byte[] image = smallImage();
        List<LostItemPhotoDto.Response> responses = race(6,
                index -> photoService.upload(itemId, owner.getId(), requestId, file(image)));
        assertThat(responses.stream().map(LostItemPhotoDto.Response::id).distinct()).hasSize(1);
        assertThat(responses.stream().map(LostItemPhotoDto.Response::createdAt).distinct()).hasSize(1);
        assertThat(photos.countByLostItem_Id(itemId)).isEqualTo(1);
    }

    @Test
    void concurrentDifferentUploadsCannotExceedFivePhotos() throws Exception {
        Long itemId = create(LostItemType.LOST);
        byte[] image = smallImage();
        List<Optional<LostItemPhotoDto.Response>> results = race(7, index -> {
            try {
                return Optional.of(photoService.upload(itemId, owner.getId(), UUID.randomUUID(), file(image)));
            } catch (BusinessException exception) {
                assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.LOST_PHOTO_LIMIT_EXCEEDED);
                return Optional.empty();
            }
        });
        assertThat(results.stream().filter(Optional::isPresent)).hasSize(5);
        assertThat(photos.countByLostItem_IdAndDeletedAtIsNull(itemId)).isEqualTo(5);
    }

    @Test
    void uploadAndCompletionCanRaceWithoutLosingEitherResult() throws Exception {
        Long itemId = create(LostItemType.LOST);
        byte[] image = smallImage();
        race(2, index -> index == 0 ? itemService.complete(itemId, owner.getId())
                : photoService.upload(itemId, owner.getId(), UUID.randomUUID(), file(image)));
        var item = itemService.findById(itemId);
        assertThat(item.status()).isEqualTo(LostItemStatus.COMPLETED);
        assertThat(item.completedAt()).isNotNull();
        assertThat(item.photos()).hasSize(1);
    }

    @Test
    void deletingPostWhileUploadingCannotLeaveOrphanedPhotoData() throws Exception {
        Long itemId = create(LostItemType.LOST);
        byte[] image = smallImage();
        race(2, index -> {
            if (index == 0) {
                itemService.delete(itemId, owner.getId());
            } else {
                try {
                    photoService.upload(itemId, owner.getId(), UUID.randomUUID(), file(image));
                } catch (BusinessException exception) {
                    assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.LOST_ITEM_NOT_FOUND);
                }
            }
            return index;
        });
        assertThat(items.findById(itemId)).isEmpty();
        assertThat(photos.countByLostItem_Id(itemId)).isZero();
    }

    @Test
    void emptyListAndPhotoContractAreAvailableInOpenApi() throws Exception {
        mvc.perform(auth(get("/lost/items"))).andExpect(status().isOk()).andExpect(content().json("[]"));
        String specification = mvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/lost/items/{id}/complete'].patch.responses['403'].content['application/json'].schema['$ref']").value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.paths['/lost/items/{itemId}/photos'].post.responses['413']").exists())
                .andExpect(jsonPath("$.paths['/lost/items/{itemId}/photos'].post.requestBody.content['multipart/form-data'].schema['$ref']").value("#/components/schemas/LostItemPhotoUploadRequest"))
                .andExpect(jsonPath("$.components.schemas.LostItemPhotoUploadRequest.required").value(org.hamcrest.Matchers.containsInAnyOrder("requestId", "image")))
                .andExpect(jsonPath("$.components.schemas.LostItemPhotoUploadRequest.properties.requestId.format").value("uuid"))
                .andExpect(jsonPath("$.paths['/lost/items/{itemId}/photos/{photoId}'].get.responses['200'].content['image/jpeg']").exists())
                .andExpect(jsonPath("$.components.schemas.LostItemResponse.properties.photos").exists())
                .andExpect(jsonPath("$.components.schemas.LostItemResponse.properties.completedAt").exists())
                .andReturn().getResponse().getContentAsString();
        Path output = Path.of("build", "api-docs", "haazy-lost-item-photos.json");
        Files.createDirectories(output.getParent());
        Files.writeString(output, specification);
    }

    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .password("unused-in-jwt-fixture").name("테스터").nickname("테스터").grade(grade).build());
    }

    private String bearer(User user) { return "Bearer " + jwt.createAccessToken(user); }
    private <B extends AbstractMockHttpServletRequestBuilder<B>> B auth(B request) {
        return request.header("Authorization", token);
    }
    private String item(Long id) { return "/lost/items/" + id; }
    private String photo(Long itemId, Long photoId) { return item(itemId) + "/photos/" + photoId; }

    private String body(LostItemType type) {
        return """
                {"type":"%s","categoryId":1,"title":"지갑","content":"검은색 지갑입니다.",
                 "location":"본관","occurredDate":"%s"}
                """.formatted(type, LocalDate.now().minusDays(1));
    }

    private Long create(LostItemType type) throws Exception {
        String result = mvc.perform(auth(post("/lost/items")).contentType(MediaType.APPLICATION_JSON).content(body(type)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(result, "$.id")).longValue();
    }

    private Long upload(Long itemId, UUID requestId, byte[] bytes) throws Exception {
        String result = mvc.perform(auth(multipart(item(itemId) + "/photos").file(file(bytes))
                        .param("requestId", requestId.toString())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(result, "$.id")).longValue();
    }

    private MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("image", "../../photo.png", "image/png", bytes);
    }

    private byte[] smallImage() throws Exception { return image("PNG", 20, 20, Color.BLUE); }

    private byte[] image(String format, int width, int height, Color color) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        try (var output = new ByteArrayOutputStream()) {
            var graphics = image.createGraphics();
            graphics.setColor(color);
            graphics.fillRect(0, 0, width, height);
            graphics.dispose();
            assertThat(ImageIO.write(image, format, output)).isTrue();
            return output.toByteArray();
        } finally { image.flush(); }
    }

    private <T> List<T> race(int count, IntFunction<T> operation) throws Exception {
        var ready = new CountDownLatch(count);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(count)) {
            var futures = IntStream.range(0, count).mapToObj(index -> executor.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent test did not start");
                return operation.apply(index);
            })).toList();
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var results = new java.util.ArrayList<T>();
            for (var future : futures) results.add(future.get(15, TimeUnit.SECONDS));
            return results;
        }
    }
}
