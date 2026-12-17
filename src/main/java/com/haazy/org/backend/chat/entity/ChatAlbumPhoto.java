package com.haazy.org.backend.chat.entity;

import com.haazy.org.backend.image.service.ImageProcessor.PreparedImage;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

// Position 1 stays in chat_message_photos so older clients can display the cover.
@Entity
@Table(name = "chat_album_photos", uniqueConstraints = @UniqueConstraint(
        name = "uk_chat_album_position", columnNames = {"message_id", "position_no"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatAlbumPhoto {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "message_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ChatMessage message;
    @Column(name = "position_no", nullable = false) private int position;
    @Column(name = "image_hash", nullable = false, length = 64) private String imageHash;
    @Column(name = "image_bytes", nullable = false, columnDefinition = "LONGBLOB") private byte[] imageBytes;
    @Column(name = "byte_size", nullable = false) private int byteSize;
    @Column(nullable = false) private int width;
    @Column(nullable = false) private int height;

    public ChatAlbumPhoto(ChatMessage message, int position, String hash, PreparedImage image) {
        this.message = message;
        this.position = position;
        imageHash = hash;
        imageBytes = image.bytes();
        byteSize = imageBytes.length;
        width = image.width();
        height = image.height();
    }
}
