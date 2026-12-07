package com.haazy.org.backend.errand.repository;

import com.haazy.org.backend.errand.entity.ErrandPhoto;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ErrandPhotoRepository extends JpaRepository<ErrandPhoto, Long> {
    long countByErrand_Id(Long errandId);

    long countByErrand_IdAndDeletedAtIsNull(Long errandId);

    Optional<ErrandPhoto> findByIdAndErrand_Id(Long id, Long errandId);

    Optional<ErrandPhoto> findByIdAndErrand_IdAndDeletedAtIsNull(Long id, Long errandId);

    @Query("""
            select photo.id as id, photo.errand.id as errandId, photo.requestId as requestId,
                   photo.byteSize as byteSize, photo.width as width, photo.height as height,
                   photo.createdAt as createdAt, photo.imageHash as imageHash, photo.deletedAt as deletedAt
            from ErrandPhoto photo where photo.errand.id = :errandId and photo.requestId = :requestId
            """)
    Optional<RetryMetadata> findRetryMetadata(@Param("errandId") Long errandId, @Param("requestId") String requestId);

    // Projection keeps binary payloads out of list/detail metadata queries.
    @Query("""
            select photo.id as id, photo.errand.id as errandId, photo.requestId as requestId,
                   photo.byteSize as byteSize, photo.width as width, photo.height as height,
                   photo.createdAt as createdAt
            from ErrandPhoto photo where photo.errand.id in :errandIds and photo.deletedAt is null
            order by photo.createdAt asc, photo.id asc
            """)
    List<Metadata> findMetadataForErrands(@Param("errandIds") Collection<Long> errandIds);

    interface Metadata {
        Long getId();
        Long getErrandId();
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
