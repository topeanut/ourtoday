package com.ourtoday.api.location;

import com.ourtoday.api.location.dto.LocationNoticeResponse;
import com.ourtoday.api.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 위치정보법 제19조 제공 사실 통보: 모아 받기(30일 요약) 또는 제공될 때마다 즉시 + 알림함 저장
 */
@Service
@RequiredArgsConstructor
public class LocationNoticeService {

    static final Duration BATCH_PERIOD = Duration.ofDays(30);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final LocationNoticeRepository noticeRepository;
    private final LocationShareRepository shareRepository;
    private final LocationAccessLogRepository accessLogRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    /** 제공이 새로 기록됐을 때 호출. 모아 받기 사용자면 건너뛴다. 호출한 트랜잭션에 참여 */
    @Transactional
    public void notifyProvision(UUID viewerId, UUID targetId, ProvisionLabel label) {
        boolean batch = shareRepository.findById(targetId).map(LocationShare::isBatchNotice).orElse(false);
        if (batch) {
            return;
        }
        Instant now = clock.instant();
        String message = nickname(viewerId) + "님에게 " + label.text + "가 제공됐어요 ("
            + HHMM.format(now.atZone(KST)) + " KST, 목적: 연인 위치 공유)";
        noticeRepository.save(LocationNotice.of(targetId, null, null, message));
        // 푸시는 커밋 후 리스너가 비동기로 (요청이 FCM 을 기다리지 않게)
        publisher.publishEvent(new LocationNoticeCreatedEvent(targetId, message));
    }

    /** 모아 받기 사용자 전원 대상 (사용자별 독립 트랜잭션은 호출 측에서). 대상 user id 목록 */
    @Transactional(readOnly = true)
    public List<UUID> batchUserIds() {
        return shareRepository.findAll().stream()
            .filter(LocationShare::isBatchNotice)
            .map(LocationShare::getUserId)
            .toList();
    }

    /**
     * 한 사용자의 30일 요약 처리. 기준 시각에서 30일이 안 지났으면 아무것도 안 함.
     * 통보를 저장했으면 푸시할 문구를 돌려준다 (푸시는 호출 측이 트랜잭션 커밋 뒤에 보냄), 없으면 null
     */
    @Transactional
    public String summarize(UUID userId) {
        LocationShare share = shareRepository.findById(userId).orElse(null);
        if (share == null || !share.isBatchNotice()) {
            return null;
        }
        Instant base = summaryBase(share);
        Instant now = clock.instant();
        if (base == null || now.isBefore(base.plus(BATCH_PERIOD))) {
            return null;
        }
        return createSummary(share, base, now);
    }

    /** 모아 받기 → 매회 받기로 바꿀 때, 기준 시각 이후 쌓인 제공 내역을 바로 요약 통보 (커밋 후 푸시) */
    @Transactional
    public void flushSummary(LocationShare share) {
        Instant base = summaryBase(share);
        if (base == null) {
            return;
        }
        String message = createSummary(share, base, clock.instant());
        if (message != null) {
            publisher.publishEvent(new LocationNoticeCreatedEvent(share.getUserId(), message));
        }
    }

    private Instant summaryBase(LocationShare share) {
        return share.getLastNoticeAt() != null ? share.getLastNoticeAt() : share.getTermsAgreedAt();
    }

    /** (base, now] 구간 제공 내역을 확인자(viewer)별로 집계해 저장하고 lastNoticeAt 을 갱신 (0건이어도). 저장했으면 문구 */
    private String createSummary(LocationShare share, Instant base, Instant now) {
        UUID userId = share.getUserId();
        Map<UUID, Long> perViewer = accessLogRepository
            .findByTargetIdAndStartedAtGreaterThanAndStartedAtLessThanEqual(userId, base, now).stream()
            .collect(Collectors.groupingBy(LocationAccessLog::getViewerId, LinkedHashMap::new, Collectors.counting()));
        String message = null;
        if (!perViewer.isEmpty()) {
            long days = Math.max(1, ChronoUnit.DAYS.between(base, now));
            if (perViewer.size() == 1) {
                var e = perViewer.entrySet().iterator().next();
                message = "지난 " + days + "일 동안 " + nickname(e.getKey()) + "님에게 위치가 " + e.getValue()
                    + "번 제공됐어요 (목적: 연인 위치 공유)";
            } else {
                String detail = perViewer.entrySet().stream()
                    .map(e -> nickname(e.getKey()) + "님에게 " + e.getValue() + "번")
                    .collect(Collectors.joining(", "));
                message = "지난 " + days + "일 동안 " + detail + " 위치가 제공됐어요 (목적: 연인 위치 공유)";
            }
            noticeRepository.save(LocationNotice.of(userId, base, now, message));
        }
        share.markNoticed(now);
        return message;
    }

    @Transactional(readOnly = true)
    public List<LocationNoticeResponse> latest(UUID userId) {
        return noticeRepository.findTop50ByUserIdOrderByCreatedAtDesc(userId).stream()
            .map(n -> new LocationNoticeResponse(n.getId(), n.getMessage(), n.getPeriodFrom(), n.getPeriodTo(), n.getCreatedAt()))
            .toList();
    }

    private String nickname(UUID userId) {
        return userRepository.findById(userId)
            .map(u -> u.getNickname())
            .filter(n -> n != null && !n.isBlank())
            .orElse("연인");
    }
}
