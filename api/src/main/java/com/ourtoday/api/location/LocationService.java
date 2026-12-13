package com.ourtoday.api.location;

import com.ourtoday.api.common.error.BusinessException;
import com.ourtoday.api.common.error.ErrorCode;
import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.couple.CoupleUnlinkingEvent;
import com.ourtoday.api.location.dto.LatLng;
import com.ourtoday.api.location.dto.PartnerLocationResponse;
import com.ourtoday.api.location.dto.PointsUploadRequest;
import com.ourtoday.api.location.dto.SharingRequest;
import com.ourtoday.api.location.dto.SharingResponse;
import com.ourtoday.api.location.dto.TrackResponse;
import com.ourtoday.api.push.DataPush;
import com.ourtoday.api.push.PushDispatcher;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LocationService {

    static final Duration PRECISE_TTL = Duration.ofMinutes(3);
    /** 폴링마다 확인자료가 쌓이지 않게 같은 viewer→target·kind 는 이 간격에 1행만 */
    static final Duration PROVISION_DEDUP = Duration.ofMinutes(10);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final LocationShareRepository shareRepository;
    private final LocationShareEventRepository eventRepository;
    private final LocationPointRepository pointRepository;
    private final LocationDailyRepository dailyRepository;
    private final PreciseRequestRepository preciseRequestRepository;
    private final LocationAccessLogRepository accessLogRepository;
    private final LocationNoticeService noticeService;
    private final LocationNoticeRepository noticeRepository;
    private final PushDispatcher pushDispatcher;
    private final CoupleService coupleService;
    private final Clock clock;

    /** 실제로 상태가 바뀔 때만 이력 append (같은 값 PUT 은 무시). 켤 때는 약관 동의 필수이며 켤 때마다 동의 정보 갱신 */
    @Transactional
    public SharingResponse setSharing(UUID userId, SharingRequest request) {
        boolean enabled = request.enabled();
        // termsAgreedAt 은 약관 동의와 만 14세 이상 확인 둘 다를 뜻한다
        if (enabled && (!Boolean.TRUE.equals(request.termsAgreed()) || !Boolean.TRUE.equals(request.ageConfirmed()))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "위치 공유를 켜려면 약관 동의와 만 14세 이상 확인이 필요합니다.");
        }
        UUID coupleId = coupleService.getConnectedCoupleId(userId);
        LocationShare share = shareRepository.findById(userId).orElse(null);
        boolean previous = share != null && share.isSharing();
        if (share == null) {
            share = shareRepository.save(LocationShare.of(userId, enabled));
        } else {
            share.changeTo(enabled);
        }
        if (enabled) {
            // 모아 받기 → 매회 받기로 바꾸면 쌓인 내역을 먼저 요약 통보 (동의 정보 갱신 전 기준점 사용)
            if (share.isBatchNotice() && !Boolean.TRUE.equals(request.batchNotice())) {
                noticeService.flushSummary(share);
            }
            share.agreeTerms(clock.instant(), Boolean.TRUE.equals(request.batchNotice()));
        }
        if (previous != enabled) {
            eventRepository.save(LocationShareEvent.of(userId, enabled, clock.instant()));
        }
        return response(coupleId, userId, enabled);
    }

    @Transactional(readOnly = true)
    public SharingResponse getSharing(UUID userId) {
        UUID coupleId = coupleService.getConnectedCoupleId(userId);
        return response(coupleId, userId, isSharing(userId));
    }

    @Transactional(readOnly = true)
    public boolean isSharing(UUID userId) {
        return shareRepository.findById(userId).map(LocationShare::isSharing).orElse(false);
    }

    /** 해당 시각 이전(포함) 가장 최근 이벤트로 판정. 이벤트가 없으면 false */
    @Transactional(readOnly = true)
    public boolean wasSharingAt(UUID userId, Instant at) {
        return eventRepository.findTopByUserIdAndAtLessThanEqualOrderByAtDesc(userId, at)
            .map(LocationShareEvent::isEnabled)
            .orElse(false);
    }

    /** 현재 공유 OFF 면 거부. ON 이면 캡처 시각에 공유 중이던 점만 저장(나머지는 조용히 버림) */
    @Transactional
    public void uploadPoints(UUID userId, PointsUploadRequest request) {
        if (!isSharing(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "위치 공유가 꺼져 있습니다.");
        }
        List<LocationPoint> kept = request.points().stream()
            .filter(p -> wasSharingAt(userId, p.capturedAt()))
            .map(p -> LocationPoint.of(userId, p.lat(), p.lng(), p.accuracy(), p.capturedAt(), p.source()))
            .toList();
        pointRepository.saveAll(kept);
    }

    /** 상대가 공유 중일 때만 최신 점을 준다. OFF 면 점이 남아 있어도 노출하지 않음 */
    @Transactional
    public PartnerLocationResponse getPartnerLocation(UUID userId) {
        UUID coupleId = coupleService.getConnectedCoupleId(userId);
        UUID partnerId = coupleService.getPartnerId(coupleId, userId);
        if (!isSharing(partnerId)) {
            return new PartnerLocationResponse(false, null, null, false);
        }
        boolean preciseActive = hasActivePreciseRequest(partnerId);
        return pointRepository.findTopByUserIdOrderByCapturedAtDesc(partnerId)
            .map(p -> {
                recordProvision(userId, partnerId, AccessKind.COARSE, ProvisionLabel.COARSE);
                return new PartnerLocationResponse(true, new LatLng(p.getLat(), p.getLng()),
                    p.getCapturedAt(), preciseActive);
            })
            .orElseGet(() -> new PartnerLocationResponse(true, null, null, preciseActive));
    }

    /**
     * 상대 일자(KST) 경로. 상대가 비공유면 없는 날과 구분되지 않도록 빈 경로. 요약이 있으면 polyline, 없으면 raw.
     * 요약은 현재 커플에서 만든 것만 — 해제 후 새 상대에게 이전 관계 시절 경로가 보이지 않게 한다
     * (raw 는 해제 때 삭제되므로 남은 건 현재 커플 기간 것)
     */
    @Transactional
    public TrackResponse getTrack(UUID userId, LocalDate date) {
        UUID coupleId = coupleService.getConnectedCoupleId(userId);
        UUID partnerId = coupleService.getPartnerId(coupleId, userId);
        if (!isSharing(partnerId)) {
            return new TrackResponse(List.of(), 0);
        }
        TrackResponse track = dailyRepository.findByUserIdAndDateAndCoupleId(partnerId, date, coupleId)
            .map(d -> new TrackResponse(PolylineSimplifier.decode(d.getPolyline()), d.getPointCount()))
            .orElseGet(() -> {
                List<LatLng> path = pointRepository
                    .findByUserIdAndCapturedAtGreaterThanEqualAndCapturedAtLessThanOrderByCapturedAtAsc(
                        partnerId, date.atStartOfDay(KST).toInstant(), date.plusDays(1).atStartOfDay(KST).toInstant())
                    .stream().map(p -> new LatLng(p.getLat(), p.getLng())).toList();
                return new TrackResponse(path, path.size());
            });
        // 경로가 실제로 나간 경우만 제공 사실로 기록
        if (!track.path().isEmpty()) {
            recordProvision(userId, partnerId, AccessKind.COARSE, ProvisionLabel.COARSE);
        }
        return track;
    }

    /**
     * 위치 제공 사실(확인자료) 기록. 같은 viewer→target·kind 가 10분 안에 이미 있으면 건너뛰고 false.
     * 새로 기록했으면 true 이고 target 에게 제공 사실을 통보한다 (모아 받기면 통보 생략)
     */
    boolean recordProvision(UUID viewerId, UUID targetId, AccessKind kind, ProvisionLabel label) {
        Instant now = clock.instant();
        if (accessLogRepository.existsByViewerIdAndTargetIdAndKindAndStartedAtAfter(
            viewerId, targetId, kind, now.minus(PROVISION_DEDUP))) {
            return false;
        }
        accessLogRepository.save(LocationAccessLog.of(viewerId, targetId, kind, now));
        noticeService.notifyProvision(viewerId, targetId, label);
        return true;
    }

    /** 활성 요청이면 만료만 연장(멱등), 아니면 새로 생성. 성공마다 접근로그 1행 + 상대에게 무음 푸시(매번, 깨우기 신뢰성) */
    @Transactional
    public void requestPrecise(UUID userId) {
        UUID coupleId = coupleService.getConnectedCoupleId(userId);
        UUID partnerId = coupleService.getPartnerId(coupleId, userId);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(PRECISE_TTL);
        List<PreciseRequest> active = preciseRequestRepository
            .findByRequesterIdAndTargetIdAndExpiresAtAfter(userId, partnerId, now);
        if (active.isEmpty()) {
            preciseRequestRepository.save(PreciseRequest.of(userId, partnerId, expiresAt));
        } else {
            active.forEach(r -> r.expireAt(expiresAt));
        }
        // 확인자료는 매번 기록하되, 통보는 같은 viewer→target 정밀 요청 10분당 1회만 (정밀 요청은 연장·재요청이 잦음)
        boolean alreadyNotified = accessLogRepository.existsByViewerIdAndTargetIdAndKindAndStartedAtAfter(
            userId, partnerId, AccessKind.PRECISE, now.minus(PROVISION_DEDUP));
        accessLogRepository.save(LocationAccessLog.of(userId, partnerId, AccessKind.PRECISE, now));
        if (!alreadyNotified) {
            noticeService.notifyProvision(userId, partnerId, ProvisionLabel.PRECISE);
        }
        pushDispatcher.sendDataToUsers(List.of(partnerId),
            new DataPush("location_precise_on", Map.of("expiresAt", expiresAt.toString())));
    }

    /** 내가 건 활성 요청을 즉시 만료하고 상대에게 off 푸시 */
    @Transactional
    public void releasePrecise(UUID userId) {
        UUID coupleId = coupleService.getConnectedCoupleId(userId);
        UUID partnerId = coupleService.getPartnerId(coupleId, userId);
        Instant now = clock.instant();
        preciseRequestRepository.findByRequesterIdAndTargetIdAndExpiresAtAfter(userId, partnerId, now)
            .forEach(r -> r.expireAt(now));
        pushDispatcher.sendDataToUsers(List.of(partnerId), new DataPush("location_precise_off", Map.of()));
    }

    @Transactional(readOnly = true)
    public boolean hasActivePreciseRequest(UUID targetUserId) {
        return preciseRequestRepository.existsByTargetIdAndExpiresAtAfter(targetUserId, clock.instant());
    }

    /**
     * 커플 해제 직전(동기 이벤트, 같은 트랜잭션)에 호출돼 상대가 아직 조회되는 시점에 정리한다.
     * 일자 요약은 본인 기록이라 유지(탈퇴 때만 삭제). 제공 기록(접근 로그)·알림은 해제 때는 유지하고
     * 동의 철회와 탈퇴 때 파기한다
     */
    @EventListener
    @Transactional
    public void onCoupleUnlinking(CoupleUnlinkingEvent event) {
        // 한쪽만 정리하면 남은 사람의 공유 ON/기록이 다음 커플에게 노출되므로 양쪽 모두 정리. off 푸시는 해제한 사람 기준 1회만
        purge(event.userId(), false, true);
        coupleService.getMemberIds(event.coupleId()).stream()
            .filter(id -> !id.equals(event.userId()))
            .forEach(id -> purge(id, false, false));
    }

    @Transactional
    public void purgeOnUnlink(UUID userId) {
        purge(userId, false, true);
    }

    /** 탈퇴는 완전 삭제: 해제 정리 + 일자 요약 + 제공 기록·알림. 호출 시점엔 이미 커플이 해제돼 있을 수 있어 off 푸시는 건너뜀 */
    @Transactional
    public void purgeOnWithdraw(UUID userId) {
        purge(userId, true, true);
    }

    private void purge(UUID userId, boolean deleteSummaries, boolean notifyPartner) {
        // 상대 조회는 커플이 끊기기 전에만 가능하므로 off 푸시를 먼저 보낸다 (커플 없으면 생략)
        if (notifyPartner) {
            coupleService.findPartnerId(userId).ifPresent(partnerId ->
                pushDispatcher.sendDataToUsers(List.of(partnerId), new DataPush("location_precise_off", Map.of())));
        }
        if (deleteSummaries) {
            // 탈퇴: 공유 상태·이력 행까지 완전 삭제 (OFF 이벤트를 남기지 않음)
            shareRepository.deleteById(userId);
            eventRepository.deleteByUserId(userId);
        } else {
            shareRepository.findById(userId).ifPresent(share -> {
                if (share.isEnabled()) {
                    share.changeTo(false);
                    eventRepository.save(LocationShareEvent.of(userId, false, clock.instant()));
                }
            });
        }
        pointRepository.deleteByUserId(userId);
        preciseRequestRepository.deleteByRequesterIdOrTargetId(userId, userId);
        if (deleteSummaries) {
            dailyRepository.deleteByUserId(userId);
            // 탈퇴는 동의 철회와 같게: 내 위치가 제공된 기록(target=나)과 알림함도 파기. viewer=나 기록은 상대의 기록이라 유지
            accessLogRepository.deleteAllByTarget(userId);
            noticeRepository.deleteAllByUser(userId);
        }
    }

    private SharingResponse response(UUID coupleId, UUID userId, boolean mine) {
        UUID partnerId = coupleService.getPartnerId(coupleId, userId);
        boolean batch = shareRepository.findById(userId).map(LocationShare::isBatchNotice).orElse(false);
        return new SharingResponse(mine, isSharing(partnerId), batch);
    }
}
