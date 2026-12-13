package com.ourtoday.api.common.ratelimit;

import com.ourtoday.api.common.error.BusinessException;
import com.ourtoday.api.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 무차별 대입·과부하 방지용 횟수 제한. 넘으면 429.
 * - 로그인 사용자 기능(초대코드 합류, 업로드 URL)은 사용자 기준 → IP 를 바꿔도 못 피함
 * - 로그인 전 기능(로그인·재발급·로그아웃)은 IP 기준 (Vercel 이 넘긴 X-Forwarded-For 를 forward-headers 가 반영).
 *   혹시 모든 요청이 Vercel IP 하나로 보이더라도 정상 사용이 막히지 않게 넉넉히 잡음
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    /** 초대코드 6자리(32^6) 추측 방지: 사용자당 10분에 10번 */
    static final Rule JOIN = new Rule("join", "POST", List.of("/api/v1/couples/join"), true, 10, Duration.ofMinutes(10));
    static final Rule UPLOAD = new Rule("upload", "POST",
        List.of("/api/v1/images/presigned-url", "/api/v1/users/me/profile-image/presigned-url"), true, 60, Duration.ofMinutes(1));
    static final Rule AUTH = new Rule("auth", "POST",
        List.of("/api/v1/auth/apple", "/api/v1/auth/refresh", "/api/v1/auth/logout", "/api/v1/auth/kakao/prepare"),
        false, 120, Duration.ofMinutes(1));
    private static final List<Rule> RULES = List.of(JOIN, UPLOAD, AUTH);

    private final RateLimiter limiter;

    @Value("${app.rate-limit.enabled:true}")
    private boolean enabled;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!enabled) {
            return true;
        }
        String path = request.getRequestURI();
        for (Rule rule : RULES) {
            if (rule.method().equals(request.getMethod()) && rule.paths().contains(path)) {
                String who = rule.perUser() ? currentUserKey(request) : "ip:" + request.getRemoteAddr();
                if (!limiter.tryAcquire(rule.name() + ":" + who, rule.limit(), rule.window())) {
                    response.setHeader("Retry-After", String.valueOf(rule.window().toSeconds()));
                    throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
                }
            }
        }
        return true;
    }

    /** 인증 안 된 요청은 어차피 401 이지만, 혹시 몰라 IP 로 센다 */
    private String currentUserKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UUID userId) {
            return "user:" + userId;
        }
        return "ip:" + request.getRemoteAddr();
    }

    record Rule(String name, String method, List<String> paths, boolean perUser, int limit, Duration window) {}
}
