package com.ourtoday.api.push.event;

import java.time.LocalDate;
import java.util.UUID;

public record CalendarMemoCreatedEvent(UUID coupleId, UUID authorId, LocalDate date) {
}
