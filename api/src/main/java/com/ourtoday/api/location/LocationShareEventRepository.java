package com.ourtoday.api.location;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface LocationShareEventRepository extends JpaRepository<LocationShareEvent, UUID> {

    void deleteByUserId(UUID userId);

    Optional<LocationShareEvent> findTopByUserIdAndAtLessThanEqualOrderByAtDesc(UUID userId, Instant at);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationShareEvent e where e.userId = :userId")
    void deleteAllByUser(@Param("userId") UUID userId);
}
