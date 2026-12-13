package com.ourtoday.api.location;

import com.ourtoday.api.common.error.BusinessException;
import com.ourtoday.api.common.error.ErrorCode;
import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.location.dto.LatLng;
import com.ourtoday.api.location.dto.TrackDatesResponse;
import com.ourtoday.api.location.dto.TrackResponse;
import com.ourtoday.api.push.DataPush;
import com.ourtoday.api.push.PushDispatcher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/** 본인 위치 기록 열람·삭제와 동의 철회. 커플 여부와 무관하게 본인 데이터만 다룬다 */
@Service
@RequiredArgsConstructor
public class MyLocationService {

    static final long MAX_RANGE_DAYS = 366;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final LocationShareRepository shareRepository;
    private final LocationShareEventRepository eventRepository;
    private final LocationPointRepository pointRepository;
    private final LocationDailyRepository dailyRepository;
    private final PreciseRequestRepository preciseRequestRepository;
    private final LocationAccessLogRepository accessLogRepository;
    private final LocationNoticeRepository noticeRepository;
    private final CoupleService coupleService;
    private final PushDispatcher pushDispatcher;
    private final Clock clock;

    /** 내 일자 경로: 요약(커플 무관, 내 기록) 우선, 없으면 그날 내 원본 */
    @Transactional(readOnly = true)
    public TrackResponse getMyTrack(UUID userId, LocalDate date) {
        List<LocationDaily> dailies = dailyRepository.findAllByUserIdAndDate(userId, date);
        if (!dailies.isEmpty()) {
            LocationDaily d = dailies.get(0);
            return new TrackResponse(PolylineSimplifier.decode(d.getPolyline()), d.getPointCount());
        }
        List<LatLng> path = pointRepository
            .findByUserIdAndCapturedAtGreaterThanEqualAndCapturedAtLessThanOrderByCapturedAtAsc(
                userId, dayStart(date), dayStart(date.plusDays(1)))
            .stream().map(p -> new LatLng(p.getLat(), p.getLng())).toList();
        return new TrackResponse(path, path.size());
    }

    /** 요약 날짜와 원본이 있는 날짜(KST)의 합집합, 오름차순 */
    @Transactional(readOnly = true)
    public TrackDatesResponse getMyTrackDates(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) > MAX_RANGE_DAYS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "조회 기간이 올바르지 않습니다. (최대 1년)");
        }
        TreeSet<LocalDate> dates = new TreeSet<>(dailyRepository.findDatesBetween(userId, from, to));
        pointRepository.findCapturedAtBetween(userId, dayStart(from), dayStart(to.plusDays(1)))
            .forEach(at -> dates.add(at.atZone(KST).toLocalDate()));
        return new TrackDatesResponse(List.copyOf(dates));
    }

    @Transactional
    public void deleteAllMyTrack(UUID userId) {
        pointRepository.deleteAllByUser(userId);
        dailyRepository.deleteAllByUser(userId);
    }

    @Transactional
    public void deleteMyTrack(UUID userId, LocalDate date) {
        pointRepository.deleteByUserIdAndCapturedAtBetween(userId, dayStart(date), dayStart(date.plusDays(1)));
        dailyRepository.deleteByUserIdAndDate(userId, date);
    }

    /**
     * 위치 동의 철회: 내 위치 관련 데이터를 전부 파기한다. 커플이 없어도 동작.
     * 내가 정밀 요청의 요청자/대상이었으면 상대에게 off 푸시. 내가 상대를 본 기록(viewer=나, target=상대)은 상대의 기록이라 남긴다
     */
    @Transactional
    public void withdrawConsent(UUID userId) {
        Instant now = clock.instant();
        boolean hadActivePrecise = !preciseRequestRepository.findActiveInvolving(userId, now).isEmpty();
        if (hadActivePrecise) {
            coupleService.findPartnerId(userId).ifPresent(partnerId ->
                pushDispatcher.sendDataToUsers(List.of(partnerId), new DataPush("location_precise_off", Map.of())));
        }
        preciseRequestRepository.deleteAllInvolving(userId);
        pointRepository.deleteAllByUser(userId);
        dailyRepository.deleteAllByUser(userId);
        eventRepository.deleteAllByUser(userId);
        accessLogRepository.deleteAllByTarget(userId);
        noticeRepository.deleteAllByUser(userId);
        shareRepository.deleteById(userId);
    }

    private static Instant dayStart(LocalDate date) {
        return date.atStartOfDay(KST).toInstant();
    }
}
