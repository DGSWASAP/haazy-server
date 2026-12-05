package com.haazy.org.backend.lost.repository;

import com.haazy.org.backend.lost.entity.LostItemPhoto;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LostItemPhotoRepository extends JpaRepository<LostItemPhoto, Long> {
    long countByLostItem_Id(Long itemId);

    long countByLostItem_IdAndDeletedAtIsNull(Long itemId);

    Optional<LostItemPhoto> findByIdAndLostItem_Id(Long id, Long itemId);

    Optional<LostItemPhoto> findByIdAndLostItem_IdAndDeletedAtIsNull(Long id, Long itemId);

    @Query("""
            select photo.id as id, photo.lostItem.id as lostItemId, photo.requestId as requestId,
                   photo.byteSize as byteSize, photo.width as width, photo.height as height,
                   photo.createdAt as createdAt, photo.imageHash as imageHash, photo.deletedAt as deletedAt
            from LostItemPhoto photo where photo.lostItem.id = :itemId and photo.requestId = :requestId
            """)
    Optional<RetryMetadata> findRetryMetadata(@Param("itemId") Long itemId, @Param("requestId") String requestId);

    // Projection keeps binary payloads out of list/detail metadata queries.
    @Query("""
            select photo.id as id, photo.lostItem.id as lostItemId, photo.requestId as requestId,
                   photo.byteSize as byteSize, photo.width as width, photo.height as height,
                   photo.createdAt as createdAt
            from LostItemPhoto photo where photo.lostItem.id in :itemIds and photo.deletedAt is null
            order by photo.createdAt asc, photo.id asc
            """)
    List<Metadata> findMetadataForItems(@Param("itemIds") Collection<Long> itemIds);

    interface Metadata {
        Long getId();
        Long getLostItemId();
        String getRequestId();
        long getByteSize();
        int getWidth();
        int getHeight();
        LocalDateTime getCreatedAt();
    }

    interface RetryMetadata extends Metadata {
        String getImageHash();
        LocalDateTime getDeletedAt();
    }
}
