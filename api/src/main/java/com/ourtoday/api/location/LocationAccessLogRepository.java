package com.ourtoday.api.location;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface LocationAccessLogRepository extends JpaRepository<LocationAccessLog, UUID> {

    boolean existsByViewerIdAndTargetIdAndKindAndStartedAtAfter(UUID viewerId, UUID targetId, AccessKind kind, Instant after);

    List<LocationAccessLog> findByTargetIdAndStartedAtGreaterThanAndStartedAtLessThanEqual(UUID targetId, Instant after, Instant until);

    void deleteByStartedAtBefore(Instant cutoff);

    /** 내 위치가 제공된 기록(target=나) 전체 삭제 — 동의 철회 시 파기 */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationAccessLog l where l.targetId = :targetId")
    void deleteAllByTarget(@Param("targetId") UUID targetId);
}
