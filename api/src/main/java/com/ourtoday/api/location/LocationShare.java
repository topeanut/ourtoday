package com.ourtoday.api.location;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * 사용자별 위치 공유 ON/OFF 현재 상태
 */
@Entity
@Table(name = "location_shares")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LocationShare {

    public static final String LOCATION_TERMS_VERSION = "2026-12";

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false)
    private boolean enabled;

    /** 약관 동의 시각·버전 (켤 때마다 갱신). 동의 이전 행은 null */
    @Column(name = "terms_agreed_at")
    private Instant termsAgreedAt;

    @Column(name = "terms_version", length = 20)
    private String termsVersion;

    /** true 면 제공 내역을 30일 모아 통보, null/false 면 제공될 때마다 통보 */
    @Column(name = "batch_notice")
    private Boolean batchNotice;

    /** 마지막 제공 내역 통보 시각 (모아 받기 기준점) */
    @Column(name = "last_notice_at")
    private Instant lastNoticeAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static LocationShare of(UUID userId, boolean enabled) {
        LocationShare share = new LocationShare();
        share.userId = userId;
        share.enabled = enabled;
        return share;
    }

    public void agreeTerms(Instant at, boolean batchNotice) {
        this.termsAgreedAt = at;
        this.termsVersion = LOCATION_TERMS_VERSION;
        this.batchNotice = batchNotice;
    }

    public boolean isBatchNotice() {
        return Boolean.TRUE.equals(batchNotice);
    }

    public void markNoticed(Instant at) {
        this.lastNoticeAt = at;
    }

    public void changeTo(boolean enabled) {
        this.enabled = enabled;
    }
}
