package com.ourtoday.api.location;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LocationNoticeRepository extends JpaRepository<LocationNotice, UUID> {

    List<LocationNotice> findTop50ByUserIdOrderByCreatedAtDesc(UUID userId);

    void deleteByUserId(UUID userId);
}
