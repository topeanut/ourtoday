package com.ourtoday.api.location;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface LocationAccessLogRepository extends JpaRepository<LocationAccessLog, UUID> {

    boolean existsByViewerIdAndTargetIdAndKindAndStartedAtAfter(UUID viewerId, UUID targetId, AccessKind kind, Instant after);

    List<LocationAccessLog> findByTargetIdAndStartedAtGreaterThanAndStartedAtLessThanEqual(UUID targetId, Instant after, Instant until);

    void deleteByStartedAtBefore(Instant cutoff);
}
