package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityComment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommunityCommentRepository extends JpaRepository<CommunityComment, Long> {

    List<CommunityComment> findAllByPostIdOrderByCreatedAtAscIdAsc(Long postId);

    List<CommunityComment> findAllByPostIdAndParentIdOrderByCreatedAtAscIdAsc(
            Long postId, Long parentId);
}
