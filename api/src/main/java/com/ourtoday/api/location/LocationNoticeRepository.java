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

    /** 보관기간이 지난 알림 삭제 */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationNotice n where n.createdAt < :cutoff")
    void deleteOlderThan(@Param("cutoff") java.time.Instant cutoff);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from LocationNotice n where n.userId = :userId")
    void deleteAllByUser(@Param("userId") UUID userId);
}
