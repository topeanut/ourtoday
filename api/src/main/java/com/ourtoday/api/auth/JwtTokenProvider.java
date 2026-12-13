package com.ourtoday.api.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private static final String CLAIM_TYPE = "typ";
    private static final String TYPE_ACCESS = "access";
    private static final String TYPE_REFRESH = "refresh";
    /** 리프레시 토큰이 속한 로그인 세션(auth_sessions.id). 로그아웃·탈퇴 때 세션을 지우면 그 토큰은 더 못 씀 */
    private static final String CLAIM_SESSION = "sid";

    private final JwtProperties properties;
    private SecretKey key;

    @PostConstruct
    void init() {
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
    }

    public String generateAccessToken(UUID userId) {
        return generate(userId, TYPE_ACCESS, null, properties.accessTokenValidityMs());
    }

    /**
     * 세션 없는(sid 없는) 예전 형식의 리프레시 토큰. 테스트·하위 호환 확인용 — 실제 발급은 {@link RefreshTokenService#issue}
     */
    public String generateRefreshToken(UUID userId) {
        return generate(userId, TYPE_REFRESH, null, properties.refreshTokenValidityMs());
    }

    /** 액세스 토큰 재발급 전용 (API 호출에는 못 씀). sessionId 세션이 살아 있는 동안만 유효 */
    public String generateRefreshToken(UUID userId, UUID sessionId) {
        return generate(userId, TYPE_REFRESH, sessionId, properties.refreshTokenValidityMs());
    }

    /** 액세스 토큰 → userId. 리프레시 토큰이면 거부 (typ 없는 기존 토큰은 액세스로 취급) */
    public UUID parseUserId(String token) {
        Claims claims = parse(token);
        if (TYPE_REFRESH.equals(claims.get(CLAIM_TYPE, String.class))) {
            throw new JwtException("refresh token 은 API 호출에 사용할 수 없음");
        }
        return UUID.fromString(claims.getSubject());
    }

    /** 리프레시 토큰 → (userId, sessionId). sessionId 는 예전 형식 토큰이면 null */
    public RefreshClaims parseRefresh(String token) {
        Claims claims = parse(token);
        if (!TYPE_REFRESH.equals(claims.get(CLAIM_TYPE, String.class))) {
            throw new JwtException("refresh token 아님");
        }
        String sid = claims.get(CLAIM_SESSION, String.class);
        return new RefreshClaims(UUID.fromString(claims.getSubject()), sid == null ? null : UUID.fromString(sid));
    }

    public record RefreshClaims(UUID userId, UUID sessionId) {}

    private String generate(UUID userId, String type, UUID sessionId, long validityMs) {
        Date now = new Date();
        return Jwts.builder()
            .subject(userId.toString())
            .claim(CLAIM_TYPE, type)
            .claim(CLAIM_SESSION, sessionId == null ? null : sessionId.toString())
            .issuedAt(now)
            .expiration(new Date(now.getTime() + validityMs))
            .signWith(key)
            .compact();
    }

    private Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }
}
