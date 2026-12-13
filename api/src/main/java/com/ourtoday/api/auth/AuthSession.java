package com.ourtoday.api.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * 로그인 세션 (기기·브라우저 하나당 하나). 리프레시 토큰의 sid 가 이 id 를 가리킨다.
 * 행을 지우면 그 세션의 리프레시 토큰은 서명이 맞아도 재발급이 안 됨 → 로그아웃·탈퇴 시 토큰 무효화.
 * 앱(웹뷰)과 네이티브 위치 업로드가 같은 토큰을 각자 갱신하므로, 토큰 1회용이 아니라 세션 단위로 끊는다
 */
@Entity
@Table(name = "auth_sessions", indexes = @Index(name = "idx_auth_sessions_user", columnList = "user_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuthSession {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** 마지막 재발급 시각. 리프레시 토큰 유효기간보다 오래 안 쓰였으면 만료로 보고 정리 */
    @Column(name = "last_used_at", nullable = false)
    private Instant lastUsedAt;

    public static AuthSession start(UUID userId, Instant now) {
        AuthSession session = new AuthSession();
        session.id = UUID.randomUUID();
        session.userId = userId;
        session.createdAt = now;
        session.lastUsedAt = now;
        return session;
    }

    public void touch(Instant now) {
        this.lastUsedAt = now;
    }
}
