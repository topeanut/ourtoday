package com.ourtoday.api.location;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PreciseRequestRepository extends JpaRepository<PreciseRequest, UUID> {

    void deleteByRequesterIdOrTargetId(UUID requesterId, UUID targetId);

    boolean existsByTargetIdAndExpiresAtAfter(UUID targetId, Instant now);

    List<PreciseRequest> findByRequesterIdAndTargetIdAndExpiresAtAfter(UUID requesterId, UUID targetId, Instant now);

    @Query("select r from PreciseRequest r where (r.requesterId = :userId or r.targetId = :userId) and r.expiresAt > :now")
    List<PreciseRequest> findActiveInvolving(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PreciseRequest r where r.requesterId = :userId or r.targetId = :userId")
    void deleteAllInvolving(@Param("userId") UUID userId);
}
