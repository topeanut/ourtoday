package com.ourtoday.api.auth;

import com.ourtoday.api.auth.dto.TokenResponse;
import com.ourtoday.api.common.error.BusinessException;
import com.ourtoday.api.common.error.ErrorCode;
import com.ourtoday.api.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * 토큰 발급·재발급·로그아웃. 리프레시 토큰은 로그인 세션(AuthSession)에 묶여 있어 세션을 지우면 끊긴다
 */
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private final JwtTokenProvider tokenProvider;
    private final JwtProperties jwtProperties;
    private final AuthSessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    /** 로그인 성공 → 새 세션 + 토큰 */
    @Transactional
    public TokenResponse issue(UUID userId) {
        Instant now = clock.instant();
        sessionRepository.deleteStale(userId, now.minus(refreshValidity()));
        AuthSession session = sessionRepository.save(AuthSession.start(userId, now));
        return tokens(userId, session.getId());
    }

    /**
     * 재발급. 세션이 살아 있어야 함(로그아웃·탈퇴했으면 401). 리프레시 토큰도 새로 주되 같은 세션 유지.
     * sid 없는 예전 토큰은 한 번 받아 주고 새 세션으로 옮긴다 (배포 직후 전원 로그아웃 방지)
     */
    @Transactional
    public TokenResponse refresh(String refreshToken) {
        JwtTokenProvider.RefreshClaims claims;
        try {
            claims = tokenProvider.parseRefresh(refreshToken);
        } catch (RuntimeException e) {
            throw unauthorized();
        }
        if (!userRepository.existsById(claims.userId())) {
            throw unauthorized();
        }
        if (claims.sessionId() == null) {
            return issue(claims.userId());
        }
        AuthSession session = sessionRepository.findById(claims.sessionId())
            .filter(s -> s.getUserId().equals(claims.userId()))
            .orElseThrow(this::unauthorized);
        session.touch(clock.instant());
        return tokens(claims.userId(), session.getId());
    }

    /** 로그아웃: 이 토큰의 세션을 끊는다. 이미 끊겼거나 잘못된 토큰이어도 조용히 성공 */
    @Transactional
    public void revoke(String refreshToken) {
        try {
            UUID sessionId = tokenProvider.parseRefresh(refreshToken).sessionId();
            if (sessionId != null) {
                sessionRepository.deleteById(sessionId);
            }
        } catch (RuntimeException ignored) {
            // 만료·위조 토큰 → 끊을 세션 없음
        }
    }

    /** 탈퇴 등: 이 사용자의 모든 기기 세션 종료 */
    @Transactional
    public void revokeAll(UUID userId) {
        sessionRepository.deleteByUserId(userId);
    }

    private TokenResponse tokens(UUID userId, UUID sessionId) {
        return new TokenResponse(tokenProvider.generateAccessToken(userId),
            tokenProvider.generateRefreshToken(userId, sessionId));
    }

    private Duration refreshValidity() {
        return Duration.ofMillis(jwtProperties.refreshTokenValidityMs());
    }

    private BusinessException unauthorized() {
        return new BusinessException(ErrorCode.UNAUTHORIZED, "다시 로그인해 주세요.");
    }
}
