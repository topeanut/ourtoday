package com.ourtoday.api.location;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/** 모아 받기(30일) 사용자에게 제공 내역 요약을 통보 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocationNoticeScheduler {

    private final LocationNoticeService noticeService;
    private final TransactionTemplate tx;

    @Scheduled(cron = "0 0 10 * * *", zone = "Asia/Seoul")
    public void runDaily() {
        for (UUID userId : noticeService.batchUserIds()) {
            // 한 명이 실패해도 나머지는 계속, 사용자별 독립 트랜잭션
            try {
                tx.executeWithoutResult(s -> noticeService.summarize(userId));
            } catch (RuntimeException e) {
                log.error("위치 제공 요약 통보 실패 userId={}", userId, e);
            }
        }
    }
}
