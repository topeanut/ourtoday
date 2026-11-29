package com.ourtoday.api.post;

import com.ourtoday.api.location.EncryptedDoubleConverter;
import com.ourtoday.api.location.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 3줄 일기
 */
@Entity
@Table(name = "posts", indexes = {
    @Index(name = "idx_posts_couple_date", columnList = "couple_id, posted_date"),
    @Index(name = "idx_posts_couple_author", columnList = "couple_id, author_id, created_at")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Post {

    public static final int CONTENT_MAX_LENGTH = 300;
    public static final int MAX_IMAGES = 4;
    public static final int PLACE_NAME_MAX_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "couple_id", nullable = false)
    private UUID coupleId;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Column(nullable = false, length = CONTENT_MAX_LENGTH)
    private String content;

    /** 기록 대상 날짜 (작년 오늘 조회 기준) */
    @Column(name = "posted_date", nullable = false)
    private LocalDate postedDate;

    /*
     * 첨부 장소는 암호문으로 저장 (place_*_enc). 예전 평문 컬럼(place_lat/place_lng/place_name)의 값은
     * LocationEncryptionMigrator 가 시작 시 옮기고 비운다. 장소명 길이 제한은 요청 DTO 에서 평문 기준으로 검증
     */
    @Convert(converter = EncryptedDoubleConverter.class)
    @Column(name = "place_lat_enc", columnDefinition = "text")
    private Double placeLat;

    @Convert(converter = EncryptedDoubleConverter.class)
    @Column(name = "place_lng_enc", columnDefinition = "text")
    private Double placeLng;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "place_name_enc", columnDefinition = "text")
    private String placeName;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static Post create(UUID coupleId, UUID authorId, String content, LocalDate postedDate,
                              Double placeLat, Double placeLng, String placeName) {
        Post post = new Post();
        post.coupleId = coupleId;
        post.authorId = authorId;
        post.content = content;
        post.postedDate = postedDate;
        post.updateLocation(placeLat, placeLng, placeName);
        return post;
    }

    public void update(String content, LocalDate postedDate) {
        this.content = content;
        this.postedDate = postedDate;
    }

    public void updateLocation(Double placeLat, Double placeLng, String placeName) {
        this.placeLat = placeLat;
        this.placeLng = placeLng;
        this.placeName = placeName;
    }

    public boolean isWrittenBy(UUID userId) {
        return authorId.equals(userId);
    }
}
