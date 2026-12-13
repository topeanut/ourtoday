package com.ourtoday.api.location.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 켤 때(enabled=true)는 termsAgreed=true 와 ageConfirmed(만 14세 이상 확인)=true 필수(서버에서 강제).
 * batchNotice=true 면 제공 내역을 30일 모아 통보
 */
public record SharingRequest(@NotNull Boolean enabled, Boolean termsAgreed, Boolean ageConfirmed, Boolean batchNotice) {
}
