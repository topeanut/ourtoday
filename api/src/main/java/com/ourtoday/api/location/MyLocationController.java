package com.ourtoday.api.location;

import com.ourtoday.api.common.error.BusinessException;
import com.ourtoday.api.common.error.ErrorCode;
import com.ourtoday.api.common.guard.RequireProfile;
import com.ourtoday.api.location.dto.LocationNoticeResponse;
import com.ourtoday.api.location.dto.TrackDatesResponse;
import com.ourtoday.api.location.dto.TrackResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 본인 위치 기록·알림함·동의 철회. 커플 해제 후에도 쓸 수 있어야 하므로 @RequireCouple 없이 별도 컨트롤러로 둔다 */
@Tag(name = "Location", description = "내 위치 기록 열람·삭제, 동의 철회")
@RestController
@RequestMapping("/api/v1/location")
@RequiredArgsConstructor
@RequireProfile
public class MyLocationController {

    private final MyLocationService myLocationService;
    private final LocationNoticeService noticeService;
    private final LocationFeature feature;

    /** 기능이 꺼져 있으면 엔드포인트가 없는 것처럼 404 */
    @ModelAttribute
    void requireEnabled() {
        if (!feature.isEnabled()) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }

    @Operation(summary = "내 일자(KST)별 이동 경로 (내 요약 우선, 없으면 원본)")
    @GetMapping("/my-track")
    public TrackResponse getMyTrack(@AuthenticationPrincipal UUID userId,
                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return myLocationService.getMyTrack(userId, date);
    }

    @Operation(summary = "내 경로가 있는 날짜 목록 (최대 1년 범위)")
    @GetMapping("/my-track/dates")
    public TrackDatesResponse getMyTrackDates(@AuthenticationPrincipal UUID userId,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return myLocationService.getMyTrackDates(userId, from, to);
    }

    @Operation(summary = "내 경로 삭제 (그날 하루만, date 필수)")
    @DeleteMapping("/my-track")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMyTrack(@AuthenticationPrincipal UUID userId,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        myLocationService.deleteMyTrack(userId, date);
    }

    @Operation(summary = "내 경로 전체 삭제 (요약 + 원본)")
    @DeleteMapping("/my-track/all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAllMyTrack(@AuthenticationPrincipal UUID userId) {
        myLocationService.deleteAllMyTrack(userId);
    }

    @Operation(summary = "위치 동의 철회 (내 위치 관련 데이터 전부 삭제)")
    @DeleteMapping("/consent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdrawConsent(@AuthenticationPrincipal UUID userId) {
        myLocationService.withdrawConsent(userId);
    }

    @Operation(summary = "내 위치가 상대에게 제공된 사실 통보 알림함 (최근 50개)")
    @GetMapping("/notices")
    public List<LocationNoticeResponse> getNotices(@AuthenticationPrincipal UUID userId) {
        return noticeService.latest(userId);
    }
}
