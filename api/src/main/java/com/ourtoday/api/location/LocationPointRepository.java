package com.ourtoday.api.location;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LocationPointRepository extends JpaRepository<LocationPoint, UUID> {

    Optional<LocationPoint> findTopByUserIdOrderByCapturedAtDesc(UUID userId);

    List<LocationPoint> findByUserIdAndCapturedAtGreaterThanEqualAndCapturedAtLessThanOrderByCapturedAtAsc(
        UUID userId, Instant from, Instant to);

    @Query("select distinct p.userId from LocationPoint p where p.capturedAt >= :from and p.capturedAt < :to")
    List<UUID> findDistinctUserIdsCapturedBetween(@Param("from") Instant from, @Param("to") Instant to);

    void deleteByUserId(UUID userId);

    void deleteByCapturedAtBefore(Instant cutoff);

    /** 본인 원본 점의 캡처 시각만 조회 (날짜 목록용, 암호화된 좌표는 읽지 않음) */
    @Query("select p.capturedAt from LocationPoint p where p.userId = :userId and p.capturedAt >= :from and p.capturedAt < :to")
    List<Instant> findCapturedAtBetween(@Param("userId") UUID userId, @Param("from") Instant from, @Param("to") Instant to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationPoint p where p.userId = :userId and p.capturedAt >= :from and p.capturedAt < :to")
    void deleteByUserIdAndCapturedAtBetween(@Param("userId") UUID userId, @Param("from") Instant from, @Param("to") Instant to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationPoint p where p.userId = :userId")
    void deleteAllByUser(@Param("userId") UUID userId);
}
