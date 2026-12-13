package com.ourtoday.api.location;

import com.ourtoday.api.push.PushConfig;
import com.ourtoday.api.push.PushDispatcher;
import com.ourtoday.api.push.PushMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/** 통보 저장이 커밋된 뒤에만, 요청 스레드 밖에서 푸시를 보낸다. 실패해도 알림함 행은 남는다 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocationNoticePushListener {

    static final String PUSH_PATH = "/location";
    static final String PUSH_TYPE = "location_notice";

    private final PushDispatcher dispatcher;

    @Async(PushConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNoticeCreated(LocationNoticeCreatedEvent event) {
        try {
            dispatcher.sendToUsers(List.of(event.userId()), new PushMessage(event.message(), PUSH_PATH, PUSH_TYPE));
        } catch (RuntimeException e) {
            log.warn("위치 제공 통보 푸시 실패", e);
        }
    }
}
