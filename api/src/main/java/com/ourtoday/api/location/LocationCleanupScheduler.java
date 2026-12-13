package com.ourtoday.api.location;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class LocationCleanupScheduler {

    private static final int RETENTION_DAYS = 90;
    /** 위치정보법상 확인자료 보관: 6개월 이상, 1년 보관 */
    private static final int ACCESS_LOG_RETENTION_DAYS = 365;

    /** 알림함 보관: 1년 */
    private static final int NOTICE_RETENTION_DAYS = 365;

    private final LocationPointRepository pointRepository;
    private final LocationAccessLogRepository accessLogRepository;
    private final LocationNoticeRepository noticeRepository;
    private final Clock clock;
    private final TransactionTemplate tx;

    /** 세 정리는 서로 독립 — 하나가 실패해도 다른 하나는 수행 */
    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void deleteExpiredPoints() {
        try {
            tx.executeWithoutResult(s -> pointRepository.deleteByCapturedAtBefore(
                clock.instant().minus(RETENTION_DAYS, ChronoUnit.DAYS)));
        } catch (RuntimeException e) {
            log.error("위치 원본 정리 실패", e);
        }
        try {
            tx.executeWithoutResult(s -> accessLogRepository.deleteByStartedAtBefore(
                clock.instant().minus(ACCESS_LOG_RETENTION_DAYS, ChronoUnit.DAYS)));
        } catch (RuntimeException e) {
            log.error("위치 확인자료 정리 실패", e);
        }
        try {
            tx.executeWithoutResult(s -> noticeRepository.deleteOlderThan(
                clock.instant().minus(NOTICE_RETENTION_DAYS, ChronoUnit.DAYS)));
        } catch (RuntimeException e) {
            log.error("위치 제공 알림 정리 실패", e);
        }
    }
}
