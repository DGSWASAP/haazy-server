package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityComment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommunityCommentRepository extends JpaRepository<CommunityComment, Long> {

    List<CommunityComment> findAllByPostIdOrderByCreatedAtAscIdAsc(Long postId);

    List<CommunityComment> findAllByPostIdAndParentIdOrderByCreatedAtAscIdAsc(
            Long postId, Long parentId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM CommunityComment comment WHERE comment.parentId = :parentId")
    int deleteAllByParentId(@Param("parentId") Long parentId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM CommunityComment comment WHERE comment.postId = :postId")
    int deleteAllByPostId(@Param("postId") Long postId);
}
