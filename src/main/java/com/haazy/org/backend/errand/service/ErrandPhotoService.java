package com.haazy.org.backend.errand.service;

import com.haazy.org.backend.errand.dto.ErrandPhotoDto.Response;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.entity.ErrandPhoto;
import com.haazy.org.backend.errand.repository.ErrandPhotoRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ErrandPhotoService {
    public static final int MAX_PHOTOS = 5;
    private final ErrandRepository errands;
    private final ErrandPhotoRepository photos;
    private final ImageProcessor images;
    private final TransactionTemplate writes;

    public ErrandPhotoService(ErrandRepository errands, ErrandPhotoRepository photos,
                              ImageProcessor images, PlatformTransactionManager transactionManager) {
        this.errands = errands;
        this.photos = photos;
        this.images = images;
        this.writes = new TransactionTemplate(transactionManager);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(propagation = Propagation.NEVER)
    public Response upload(Long errandId, Long authorId, UUID requestId, MultipartFile image) {
        if (requestId == null) throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        // Decode outside a transaction/row lock, after checking JWT ownership.
        requireAuthor(errands.findById(errandId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_NOT_FOUND)), authorId);
        var prepared = images.prepare(image, 2048);
        String hash = hash(prepared.bytes());
        return Objects.requireNonNull(writes.execute(status -> {
            Errand errand = ownedForUpdate(errandId, authorId);
            ErrandPhoto previous = photos.findByErrand_IdAndRequestId(errandId, requestId.toString()).orElse(null);
            if (previous != null) {
                if (previous.getDeletedAt() != null || !previous.getImageHash().equals(hash)) {
                    throw new BusinessException(ErrorCode.ERRAND_PHOTO_REQUEST_CONFLICT);
                }
                // A delayed successful retry may return its result after selection without modifying the post.
                return Response.from(previous);
            }
            requireEditable(errand);
            if (photos.countByErrand_IdAndDeletedAtIsNull(errandId) >= MAX_PHOTOS) {
                throw new BusinessException(ErrorCode.ERRAND_PHOTO_LIMIT_EXCEEDED);
            }
            return Response.from(photos.saveAndFlush(new ErrandPhoto(errand, requestId.toString(), hash,
                    prepared.bytes(), prepared.width(), prepared.height())));
        }));
    }

    @Transactional(readOnly = true)
    public byte[] download(Long errandId, Long photoId) {
        return photos.findByIdAndErrand_IdAndDeletedAtIsNull(photoId, errandId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_PHOTO_NOT_FOUND)).getImageBytes();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Long errandId, Long photoId, Long authorId) {
        Errand errand = ownedForUpdate(errandId, authorId);
        ErrandPhoto photo = photos.findByIdAndErrand_Id(photoId, errandId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_PHOTO_NOT_FOUND));
        if (photo.getDeletedAt() != null) return;
        requireEditable(errand);
        // Retain the UUID until post deletion, so a late upload cannot restore deleted bytes.
        photo.remove();
    }

    private Errand ownedForUpdate(Long errandId, Long authorId) {
        if (!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                TransactionDefinition.ISOLATION_READ_COMMITTED)) {
            throw new IllegalStateException("Errand photo writes require READ_COMMITTED");
        }
        // Selection, cancellation and post deletion lock this same row before any child or money changes.
        Errand errand = errands.findByIdForUpdate(errandId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_NOT_FOUND));
        requireAuthor(errand, authorId);
        return errand;
    }

    private void requireAuthor(Errand errand, Long authorId) {
        if (!errand.getRequesterId().equals(authorId)) throw new BusinessException(ErrorCode.ERRAND_ACCESS_DENIED);
    }

    private void requireEditable(Errand errand) {
        if (!"MATCHING".equals(errand.getStatus())) throw new BusinessException(ErrorCode.ERRAND_NOT_EDITABLE);
    }

    private String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
