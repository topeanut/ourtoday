package com.ourtoday.api.location.dto;

import java.time.Instant;
import java.util.UUID;

public record LocationNoticeResponse(UUID id, String message, Instant periodFrom, Instant periodTo, Instant createdAt) {
}
