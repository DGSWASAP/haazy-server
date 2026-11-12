package com.haazy.org.backend.community.service;

import com.haazy.org.backend.category.repository.CategoryRepository;
import com.haazy.org.backend.community.dto.CommunityPostDto.CreateRequest;
import com.haazy.org.backend.community.dto.CommunityPostDto.Response;
import com.haazy.org.backend.community.dto.CommunityPostDto.UpdateRequest;
import com.haazy.org.backend.community.entity.CommunityPost;
import com.haazy.org.backend.community.repository.CommunityCommentRepository;
import com.haazy.org.backend.community.repository.CommunityLikeRepository;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.common.BoardLimits;
import com.haazy.org.backend.user.entity.User;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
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

    @Transactional
    public Response create(Long authorId, CreateRequest request) {
        validateCategoryExists(request.categoryId());
        CommunityPost post = CommunityPost.builder()
                .authorId(authorId)
                .categoryId(request.categoryId())
                .title(request.title().trim())
                .content(request.content().trim())
                .build();
        return Response.from(communityPostRepository.save(post), authors.nickname(authorId));
    }

    @Transactional(readOnly = true)
    public List<Response> findAll(int page, int size) {
        var posts = communityPostRepository.findAll(BoardLimits.page(page, size)).getContent();
        var nicknames = authors.nicknames(posts.stream().map(CommunityPost::getAuthorId));
        return posts.stream().map(post -> Response.from(post,
                nicknames.getOrDefault(post.getAuthorId(), User.WITHDRAWN_NICKNAME))).toList();
    }

    @Transactional(readOnly = true)
    public Response findById(Long id) {
        var post = getPost(id);
        return Response.from(post, authors.nickname(post.getAuthorId()));
    }

    @Transactional
    public Response update(Long id, Long authorId, UpdateRequest request) {
        CommunityPost post = getOwnedPost(id, authorId);
        post.update(request.title().trim(), request.content().trim());
        return Response.from(post, authors.nickname(authorId));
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

    private CommunityPost getPost(Long id) {
        return communityPostRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "게시글을 찾을 수 없습니다."));
    }

    private CommunityPost getOwnedPost(Long id, Long authorId) {
        CommunityPost post = getPost(id);
        if (!post.getAuthorId().equals(authorId)) {
            throw new ResponseStatusException(FORBIDDEN, "게시글 작성자만 수정하거나 삭제할 수 있습니다.");
        }
        return post;
    }
}
