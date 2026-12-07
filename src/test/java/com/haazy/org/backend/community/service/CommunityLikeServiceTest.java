package com.haazy.org.backend.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.community.entity.CommunityLike;
import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityLikeRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:community-likes;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class CommunityLikeServiceTest {

    @Autowired CommunityLikeService service;
    @Autowired CommunityLikeRepository likes;
    @Autowired CommunityPostRepository posts;

    @Test
    void databaseRejectsASecondLikeFromTheSameUserOnTheSamePost() {
        Long postId = post();
        likes.saveAndFlush(CommunityLike.builder().postId(postId).userId(7L).build());

        assertThatThrownBy(() -> likes.saveAndFlush(CommunityLike.builder().postId(postId).userId(7L).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void secondLikeIsRejectedWithConflict() {
        Long postId = post();
        service.like(postId, 7L);

        assertThatThrownBy(() -> service.like(postId, 7L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(service.count(postId)).isEqualTo(1);
    }

    @Test
    void concurrentLikesFromTheSameUserStoreOnlyOneAndTheRestGetConflict() throws Exception {
        Long postId = post();
        int requests = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        try {
            List<Future<HttpStatus>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                Callable<HttpStatus> like = () -> {
                    start.await();
                    try {
                        service.like(postId, 7L);
                        return HttpStatus.OK;
                    } catch (ResponseStatusException e) {
                        return HttpStatus.valueOf(e.getStatusCode().value());
                    }
                };
                results.add(pool.submit(like));
            }
            start.countDown();

            List<HttpStatus> statuses = new ArrayList<>();
            for (Future<HttpStatus> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsOnly(HttpStatus.OK, HttpStatus.CONFLICT);
            assertThat(statuses).filteredOn(HttpStatus.OK::equals).hasSize(1);
            assertThat(service.count(postId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void readsOnlyTheCurrentUsersPersistedLikeAndTracksUnlike() {
        Long postId = post();
        assertThat(service.isLikedBy(postId, 7L)).isFalse();
        service.like(postId, 7L);
        assertThat(service.isLikedBy(postId, 7L)).isTrue();
        assertThat(service.isLikedBy(postId, 8L)).isFalse();
        service.unlike(postId, 7L);
        assertThat(service.isLikedBy(postId, 7L)).isFalse();
        assertThatThrownBy(() -> service.isLikedBy(Long.MAX_VALUE, 7L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private Long post() {
        return posts.saveAndFlush(CommunityPost.builder()
                .authorId(1L).categoryId(1L).title("제목").content("내용").build()).getId();
    }
}
