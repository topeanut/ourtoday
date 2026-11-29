package com.ourtoday.api.calendar;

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
 * 캘린더 메모/일정 (커플 공유)
 */
@Entity
@Table(name = "calendar_memos", indexes = @Index(name = "idx_calendar_memos_couple_date", columnList = "couple_id, memo_date"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CalendarMemo {

    public static final int TITLE_MAX_LENGTH = 50;
    public static final int DESCRIPTION_MAX_LENGTH = 1000;
    public static final int PLACE_NAME_MAX_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "couple_id", nullable = false)
    private UUID coupleId;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    /** 표시 날짜 (date 는 예약어라 컬럼명 memo_date) */
    @Column(name = "memo_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false, length = TITLE_MAX_LENGTH)
    private String title;

    @Column(length = DESCRIPTION_MAX_LENGTH)
    private String description;

    /** #RRGGBB */
    @Column(length = 7)
    private String color;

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

    public static CalendarMemo create(UUID coupleId, UUID authorId, LocalDate date, String title,
                                      String description, String color,
                                      Double placeLat, Double placeLng, String placeName) {
        CalendarMemo memo = new CalendarMemo();
        memo.coupleId = coupleId;
        memo.authorId = authorId;
        memo.update(date, title, description, color, placeLat, placeLng, placeName);
        return memo;
    }

    public void update(LocalDate date, String title, String description, String color,
                       Double placeLat, Double placeLng, String placeName) {
        this.date = date;
        this.title = title;
        this.description = description;
        this.color = color;
        this.placeLat = placeLat;
        this.placeLng = placeLng;
        this.placeName = placeName;
    }

    public boolean isWrittenBy(UUID userId) {
        return authorId.equals(userId);
    }
}
