package com.ourtoday.api.location;

import com.ourtoday.api.push.PushDispatcher;
import com.ourtoday.api.push.PushMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/** 모아 받기(30일) 사용자에게 제공 내역 요약을 통보 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocationNoticeScheduler {

    private final LocationNoticeService noticeService;
    private final PushDispatcher pushDispatcher;
    private final TransactionTemplate tx;

    @Scheduled(cron = "0 0 10 * * *", zone = "Asia/Seoul")
    public void runDaily() {
        try {
            for (UUID userId : noticeService.batchUserIds()) {
                // 한 명이 실패해도 나머지는 계속, 사용자별 독립 트랜잭션
                try {
                    String message = tx.execute(s -> noticeService.summarize(userId));
                    if (message != null) {
                        // 커밋 뒤 호출 스레드에서 바로 발송 (스케줄러는 @Async 큐를 쓰지 않음)
                        pushDispatcher.sendToUsersNow(List.of(userId), new PushMessage(
                            message, LocationNoticePushListener.PUSH_PATH, LocationNoticePushListener.PUSH_TYPE));
                    }
                } catch (RuntimeException e) {
                    log.error("위치 제공 요약 통보 실패 userId={}", userId, e);
                }
            }
        } catch (RuntimeException e) {
            log.error("위치 제공 요약 통보 작업 실패", e);
        }
    }
}
