package com.ourtoday.api.location;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface LocationAccessLogRepository extends JpaRepository<LocationAccessLog, UUID> {

    boolean existsByViewerIdAndTargetIdAndKindAndStartedAtAfter(UUID viewerId, UUID targetId, AccessKind kind, Instant after);

    void deleteByStartedAtBefore(Instant cutoff);
}
