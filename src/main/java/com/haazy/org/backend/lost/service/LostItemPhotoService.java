package com.haazy.org.backend.lost.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor;
import com.haazy.org.backend.lost.dto.LostItemPhotoDto.Response;
import com.haazy.org.backend.lost.entity.LostItem;
import com.haazy.org.backend.lost.entity.LostItemPhoto;
import com.haazy.org.backend.lost.repository.LostItemPhotoRepository;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class LostItemPhotoService {
    public static final int MAX_PHOTOS = 5;
    private final LostItemRepository items;
    private final LostItemPhotoRepository photos;
    private final ImageProcessor images;
    private final TransactionTemplate transactions;

    public Response upload(Long itemId, Long authorId, UUID requestId, MultipartFile image) {
        if (requestId == null) throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        // Check ownership before image decoding; decode outside the write transaction and row lock.
        requireAuthor(items.findById(itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOST_ITEM_NOT_FOUND)), authorId);
        var prepared = images.prepare(image, 2048);
        String hash = hash(prepared.bytes());
        return Objects.requireNonNull(transactions.execute(status -> {
            LostItem item = ownedForUpdate(itemId, authorId);
            LostItemPhoto previous = photos.findByLostItem_IdAndRequestId(itemId, requestId.toString()).orElse(null);
            if (previous != null) {
                if (previous.getDeletedAt() != null || !previous.getImageHash().equals(hash)) {
                    throw new BusinessException(ErrorCode.LOST_PHOTO_REQUEST_CONFLICT);
                }
                return Response.from(previous);
            }
            if (photos.countByLostItem_IdAndDeletedAtIsNull(itemId) >= MAX_PHOTOS) {
                throw new BusinessException(ErrorCode.LOST_PHOTO_LIMIT_EXCEEDED);
            }
            // Image and metadata commit together; rollback cannot leave orphaned disk/object-store files.
            LostItemPhoto saved = photos.saveAndFlush(new LostItemPhoto(item, requestId.toString(), hash,
                    prepared.bytes(), prepared.width(), prepared.height()));
            return Response.from(saved);
        }));
    }

    @Transactional(readOnly = true)
    public byte[] download(Long itemId, Long photoId) {
        return photos.findByIdAndLostItem_IdAndDeletedAtIsNull(photoId, itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOST_PHOTO_NOT_FOUND)).getImageBytes();
    }

    @Transactional
    public void delete(Long itemId, Long photoId, Long authorId) {
        ownedForUpdate(itemId, authorId);
        LostItemPhoto photo = photos.findByIdAndLostItem_Id(photoId, itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOST_PHOTO_NOT_FOUND));
        // Keep the request key while the post exists so delayed retries cannot restore a deleted photo.
        photo.remove();
    }

    private LostItem ownedForUpdate(Long itemId, Long authorId) {
        LostItem item = items.findByIdForUpdate(itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOST_ITEM_NOT_FOUND));
        requireAuthor(item, authorId);
        return item;
    }

    private void requireAuthor(LostItem item, Long authorId) {
        if (!item.getAuthorId().equals(authorId)) throw new BusinessException(ErrorCode.LOST_ITEM_ACCESS_DENIED);
    }

    private String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
