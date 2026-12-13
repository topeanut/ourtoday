package com.ourtoday.api.common.ratelimit;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 메모리 고정 창(fixed window) 횟수 제한. 서버가 한 대라 외부 저장소 없이 충분.
 * 키가 많이 쌓이면 만료된 창을 정리해 메모리가 계속 늘지 않게 함
 */
@Component
public class RateLimiter {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** 이번 창에서 limit 회 이하면 true(허용), 넘으면 false */
    public boolean tryAcquire(String key, int limit, Duration window) {
        Instant now = clock.instant();
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> !w.resetAt.isAfter(now));
        }
        Window w = windows.compute(key, (k, old) ->
            old == null || !old.resetAt.isAfter(now) ? new Window(now.plus(window), 1) : old.increment());
        return w.count <= limit;
    }

    private record Window(Instant resetAt, int count) {
        Window increment() {
            return new Window(resetAt, count + 1);
        }
    }
}
