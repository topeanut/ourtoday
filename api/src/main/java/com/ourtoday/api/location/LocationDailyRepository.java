package com.ourtoday.api.location;

import java.util.List;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface LocationDailyRepository extends JpaRepository<LocationDaily, UUID> {

    void deleteByUserId(UUID userId);

    Optional<LocationDaily> findByUserIdAndDate(UUID userId, LocalDate date);

    Optional<LocationDaily> findByUserIdAndDateAndCoupleId(UUID userId, LocalDate date, UUID coupleId);

    @Query("select d.date from LocationDaily d where d.userId = :userId and d.date >= :from and d.date <= :to")
    List<LocalDate> findDatesBetween(@Param("userId") UUID userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 커플과 무관하게 본인의 그날 요약 (해제 전 관계에서 만든 것 포함) */
    List<LocationDaily> findAllByUserIdAndDate(UUID userId, LocalDate date);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationDaily d where d.userId = :userId and d.date = :date")
    void deleteByUserIdAndDate(@Param("userId") UUID userId, @Param("date") LocalDate date);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationDaily d where d.userId = :userId")
    void deleteAllByUser(@Param("userId") UUID userId);
}
