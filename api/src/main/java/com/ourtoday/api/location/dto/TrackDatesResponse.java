package com.ourtoday.api.location.dto;

import java.time.LocalDate;
import java.util.List;

/** 내 경로가 있는 날짜(KST) 목록, 오름차순 */
public record TrackDatesResponse(List<LocalDate> dates) {
}
