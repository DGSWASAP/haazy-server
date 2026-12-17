package com.haazy.org.backend.community.service;

import com.haazy.org.backend.category.repository.CategoryRepository;
import com.haazy.org.backend.community.dto.CommunityPostDto.CreateRequest;
import com.haazy.org.backend.community.dto.CommunityPostDto.Response;
import com.haazy.org.backend.community.dto.CommunityPostDto.UpdateRequest;
import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityLikeRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.image.service.ImageProcessor.PreparedImage;
import com.haazy.org.backend.common.BoardLimits;
import com.haazy.org.backend.user.entity.User;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@RequiredArgsConstructor
public class CommunityPostService {

    private final CategoryRepository categoryRepository;
    private final CommunityPostRepository communityPostRepository;
    private final CommunityCommentRepository communityCommentRepository;
    private final CommunityLikeRepository communityLikeRepository;
    private final CommunityAuthors authors;
    private final CommunityPostPhotos photos;
    private final TransactionTemplate transactions;

    @Transactional
    public Response create(Long authorId, CreateRequest request) {
        return savePost(authorId, request, List.of());
    }

    public Response createWithPhotos(Long authorId, CreateRequest request, List<MultipartFile> files) {
        // Decode and re-encode all photos before borrowing a connection. The post and photos commit together.
        var images = photos.prepare(files);
        return Objects.requireNonNull(transactions.execute(status -> savePost(authorId, request, images)));
    }

    private Response savePost(Long authorId, CreateRequest request, List<PreparedImage> images) {
        validateCategoryExists(request.categoryId());
        CommunityPost post = CommunityPost.builder()
                .authorId(authorId)
                .categoryId(request.categoryId())
                .title(request.title().trim())
                .content(request.content().trim())
                .build();
        CommunityPost saved = communityPostRepository.save(post);
        var nickname = authors.nickname(authorId);
        return images.isEmpty() ? Response.from(saved, nickname)
                : Response.from(saved, nickname, photos.save(saved, images));
    }

    @Transactional(readOnly = true)
    public List<Response> findAll(int page, int size) {
        var posts = communityPostRepository.findAllByHiddenFalse(BoardLimits.page(page, size));
        var byId = authors.postAuthors(posts.stream().map(CommunityPost::getAuthorId));
        var urls = photos.urls(posts.stream().map(CommunityPost::getId).toList());
        return posts.stream().map(post -> postResponse(post, byId.get(post.getAuthorId()),
                urls.getOrDefault(post.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public Response findById(Long id) {
        var post = communityPostRepository.findByIdAndHiddenFalse(id)
                .orElseThrow(CommunityPostService::missing);
        var author = authors.postAuthors(java.util.stream.Stream.of(post.getAuthorId())).get(post.getAuthorId());
        return postResponse(post, author, photos.urls(id));
    }

    private Response postResponse(CommunityPost post,
            com.haazy.org.backend.user.repository.UserRepository.Nickname author, List<String> urls) {
        return Response.from(post, author == null ? User.WITHDRAWN_NICKNAME : author.getNickname(),
                urls, author != null && author.getWithdrawnAt() != null);
    }

    @Transactional(readOnly = true)
    public byte[] photo(Long id, Long photoId) {
        return photos.download(id, photoId);
    }

    @Transactional
    public Response update(Long id, Long authorId, UpdateRequest request) {
        CommunityPost post = getOwnedPost(id, authorId);
        if (post.isHidden()) throw missing();
        post.update(request.title().trim(), request.content().trim());
        return Response.from(post, authors.nickname(authorId), photos.urls(id));
    }

    @Transactional
    public void delete(Long id, Long authorId) {
        CommunityPost post = getOwnedPost(id, authorId);
        communityCommentRepository.deleteAllByPostId(id);
        communityLikeRepository.deleteAllByPostId(id);
        communityPostRepository.delete(post);
    }

    private void validateCategoryExists(Long categoryId) {
        if (!categoryRepository.existsById(categoryId)) {
            throw new ResponseStatusException(NOT_FOUND, "카테고리를 찾을 수 없습니다.");
        }
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(NOT_FOUND, "게시글을 찾을 수 없습니다.");
    }

    private CommunityPost getOwnedPost(Long id, Long authorId) {
        CommunityPost post = communityPostRepository.lock(id).orElseThrow(CommunityPostService::missing);
        if (!post.getAuthorId().equals(authorId)) {
            throw new ResponseStatusException(FORBIDDEN, "게시글 작성자만 수정하거나 삭제할 수 있습니다.");
        }
        return post;
    }
}
