package com.ourtoday.api.location;

import jakarta.persistence.Column;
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

import java.time.Instant;
import java.util.UUID;

/**
 * 위치 제공 사실 통보 알림함. 문구에 좌표·장소는 넣지 않는다 (period 는 요약 통보에만 채움)
 */
@Entity
@Table(name = "location_notices", indexes = @Index(name = "idx_location_notices_user_created", columnList = "user_id, created_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LocationNotice {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "period_from")
    private Instant periodFrom;

    @Column(name = "period_to")
    private Instant periodTo;

    @Column(nullable = false, columnDefinition = "text")
    private String message;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static LocationNotice of(UUID userId, Instant periodFrom, Instant periodTo, String message) {
        LocationNotice n = new LocationNotice();
        n.userId = userId;
        n.periodFrom = periodFrom;
        n.periodTo = periodTo;
        n.message = message;
        return n;
    }
}
