package com.haazy.org.backend.community.service;

import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.entity.CommunityPostPhoto;
import com.haazy.org.backend.community.repository.CommunityPostPhotoRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor;
import com.haazy.org.backend.image.service.ImageProcessor.PreparedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Component
@RequiredArgsConstructor
class CommunityPostPhotos {

    private static final int MAX_PHOTOS = 5;
    private static final int MAX_EDGE = 2048;
    private final CommunityPostPhotoRepository repository;
    private final ImageProcessor images;

    List<PreparedImage> prepare(List<MultipartFile> files) {
        if (files == null || files.isEmpty() || files.size() > MAX_PHOTOS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        long remaining = ImageProcessor.MAX_BYTES;
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) throw new BusinessException(ErrorCode.INVALID_IMAGE);
            if (file.getSize() > remaining) throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
            remaining -= file.getSize();
        }
        return files.stream().map(file -> images.prepare(file, MAX_EDGE)).toList();
    }

    List<String> save(CommunityPost post, List<PreparedImage> images) {
        List<String> urls = new ArrayList<>(images.size());
        for (int i = 0; i < images.size(); i++) {
            var photo = repository.save(new CommunityPostPhoto(post, i, images.get(i).bytes()));
            urls.add(url(post.getId(), photo.getId()));
        }
        return urls;
    }

    Map<Long, List<String>> urls(List<Long> postIds) {
        if (postIds.isEmpty()) return Map.of();
        Map<Long, List<String>> byPost = new HashMap<>();
        for (var row : repository.findIdsForPosts(postIds)) {
            byPost.computeIfAbsent(row.getPostId(), id -> new ArrayList<>())
                    .add(url(row.getPostId(), row.getPhotoId()));
        }
        return byPost;
    }

    List<String> urls(Long postId) {
        return urls(List.of(postId)).getOrDefault(postId, List.of());
    }

    byte[] download(Long postId, Long photoId) {
        return repository.findByIdAndPost_Id(photoId, postId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "게시글 사진을 찾을 수 없습니다."))
                .getImageBytes();
    }

    private String url(Long postId, Long photoId) {
        return "/community/posts/" + postId + "/photos/" + photoId;
    }
}
