package com.haazy.org.backend.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.community.dto.CommunityPostDto.CreateRequest;
import com.haazy.org.backend.community.dto.CommunityPostDto.UpdateRequest;
import com.haazy.org.backend.community.repository.CommunityPostPhotoRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:community-post-photos;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class CommunityPostPhotoIntegrationTest {
    private static final long AUTHOR = 71L;
    private static final long CATEGORY = 9991L;
    private static final CreateRequest REQUEST = new CreateRequest(CATEGORY, "제목", "내용");

    @Autowired CommunityPostService service;
    @Autowired CommunityPostRepository posts;
    @Autowired CommunityPostPhotoRepository photos;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void category() {
        jdbc.update("MERGE INTO categories (id, name, type) KEY(id) VALUES (?, ?, ?)",
                CATEGORY, "사진 테스트", "COMMUNITY");
    }

    @Test
    void persistsOrderedPhotosAcrossRequestsAndDeletesThemWithThePost() throws Exception {
        var created = service.createWithPhotos(AUTHOR, REQUEST,
                List.of(image(Color.RED), image(Color.BLUE)));
        long id = created.id();
        try {
            var urls = created.imageUrls();
            assertThat(urls).hasSize(2);
            assertThat(service.findById(id).imageUrls()).containsExactlyElementsOf(urls);
            assertThat(service.findAll(0, 100)).anySatisfy(post -> {
                assertThat(post.id()).isEqualTo(id);
                assertThat(post.imageUrls()).containsExactlyElementsOf(urls);
            });
            assertThat(service.update(id, AUTHOR, new UpdateRequest("수정", "수정 내용")).imageUrls())
                    .containsExactlyElementsOf(urls);

            long first = photoId(urls.get(0));
            long second = photoId(urls.get(1));
            byte[] jpeg = service.photo(id, first);
            assertThat(jpeg).startsWith((byte) 0xff, (byte) 0xd8);
            assertThat(decodedColor(jpeg).getRed()).isGreaterThan(220);
            assertThat(decodedColor(service.photo(id, second)).getBlue()).isGreaterThan(220);
            assertThatThrownBy(() -> service.photo(id + 1, first))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
            assertThatThrownBy(() -> service.delete(id, AUTHOR + 1))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        } finally {
            service.delete(id, AUTHOR);
        }
        assertThat(photos.findIdsForPosts(List.of(id))).isEmpty();
    }

    @Test
    void rejectsInvalidImagesAndTooManyPhotosWithoutCreatingAPost() throws Exception {
        long before = posts.countByAuthorId(AUTHOR);
        var image = image(Color.RED);
        var invalid = new MockMultipartFile("photos", "fake.jpg", "image/jpeg", new byte[] {1, 2, 3});
        assertThatThrownBy(() -> service.createWithPhotos(AUTHOR, REQUEST, List.of(image, invalid)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_IMAGE));
        assertThatThrownBy(() -> service.createWithPhotos(AUTHOR, REQUEST, Collections.nCopies(6, image)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        var tooLarge = new MockMultipartFile("photos", "large.jpg", "image/jpeg", new byte[3 * 1024 * 1024]);
        assertThatThrownBy(() -> service.createWithPhotos(AUTHOR, REQUEST, List.of(tooLarge, tooLarge)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.IMAGE_TOO_LARGE));
        assertThat(posts.countByAuthorId(AUTHOR)).isEqualTo(before);
    }

    private long photoId(String url) {
        return Long.parseLong(url.substring(url.lastIndexOf('/') + 1));
    }

    private Color decodedColor(byte[] jpeg) throws Exception {
        return new Color(ImageIO.read(new ByteArrayInputStream(jpeg)).getRGB(8, 8));
    }

    private MockMultipartFile image(Color color) throws Exception {
        var source = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        var graphics = source.createGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, 16, 16);
        graphics.dispose();
        var png = new ByteArrayOutputStream();
        ImageIO.write(source, "PNG", png);
        return new MockMultipartFile("photos", "image.png", "image/png", png.toByteArray());
    }
}
