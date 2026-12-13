package com.ourtoday.api.location;

import java.util.UUID;

/** 알림함에 통보가 저장됐음 — 커밋 후 푸시 발송용 (문구에 좌표·장소 없음) */
public record LocationNoticeCreatedEvent(UUID userId, String message) {
}
