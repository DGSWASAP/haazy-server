package com.haazy.org.backend.community.repository;

import com.haazy.org.backend.community.entity.CommunityPostPhoto;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommunityPostPhotoRepository extends JpaRepository<CommunityPostPhoto, Long> {

    interface PhotoId {
        Long getPostId();
        Long getPhotoId();
    }

    @Query("""
            select p.post.id as postId, p.id as photoId
            from CommunityPostPhoto p
            where p.post.id in (:postIds)
            order by p.post.id, p.sortOrder
            """)
    List<PhotoId> findIdsForPosts(@Param("postIds") Collection<Long> postIds);

    Optional<CommunityPostPhoto> findByIdAndPost_Id(Long id, Long postId);


    @Query("select p from CommunityPostPhoto p where p.id = :id and p.post.id = :postId and p.post.hidden = false")
    Optional<CommunityPostPhoto> findVisible(@Param("id") Long id, @Param("postId") Long postId);
}
