package com.ourtoday.api.location;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LocationNoticeRepository extends JpaRepository<LocationNotice, UUID> {

    List<LocationNotice> findTop50ByUserIdOrderByCreatedAtDesc(UUID userId);

    void deleteByUserId(UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationNotice n where n.userId = :userId")
    void deleteAllByUser(@Param("userId") UUID userId);
}
