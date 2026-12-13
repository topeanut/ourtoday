package com.ourtoday.api.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record UserSettingsResponse(
    @Schema(description = "작년 오늘 알림") boolean notifyMemoryToday,
    @Schema(description = "상대가 기록 작성 시 알림") boolean notifyPartnerPost,
    @Schema(description = "상대가 반응 남길 시 알림") boolean notifyReaction,
    @Schema(description = "상대가 내 기록·내가 댓글 단 기록에 댓글 남길 시 알림") boolean notifyComment,
    @Schema(description = "상대가 캘린더 메모 작성 시 알림") boolean notifyCalendarMemo
) {}
