package com.ourtoday.api.location;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 시작 시 1회: 평문으로 저장돼 있던 위치 데이터를 암호화로 옮긴다 (여러 번 돌아도 안전).
 * <ul>
 *   <li>이전 평문 테이블 location_points 가 있으면 행을 암호화 테이블로 옮기고 삭제</li>
 *   <li>location_daily 의 평문 polyline 을 암호문으로 교체</li>
 * </ul>
 * 좌표 값은 로그에 남기지 않는다 (건수만)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocationEncryptionMigrator {

    private static final String LEGACY_POINTS = "location_points";

    private final JdbcTemplate jdbc;
    private final LocationPointRepository pointRepository;
    private final LocationCrypto crypto;
    private final TransactionTemplate tx;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        migrate();
    }

    public void migrate() {
        tx.executeWithoutResult(status -> {
            migrateLegacyPoints();
            encryptPlainPolylines();
        });
    }

    private void migrateLegacyPoints() {
        if (!tableExists(LEGACY_POINTS)) {
            return;
        }
        List<LocationPoint> rows = jdbc.query(
            "select user_id, lat, lng, accuracy, captured_at, source from " + LEGACY_POINTS,
            (rs, i) -> LocationPoint.of(
                rs.getObject("user_id", UUID.class),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                (Double) rs.getObject("accuracy"),
                rs.getTimestamp("captured_at").toInstant(),
                PointSource.valueOf(rs.getString("source"))));
        pointRepository.saveAll(rows);
        pointRepository.flush();
        jdbc.execute("drop table " + LEGACY_POINTS);
        log.info("평문 위치 포인트 {}건을 암호화 테이블로 옮기고 이전 테이블을 삭제했습니다", rows.size());
    }

    private void encryptPlainPolylines() {
        List<Object[]> plain = new ArrayList<>();
        jdbc.query("select id, polyline from location_daily where polyline not like 'enc:%'",
            rs -> {
                plain.add(new Object[]{rs.getObject("id", UUID.class), rs.getString("polyline")});
            });
        for (Object[] row : plain) {
            jdbc.update("update location_daily set polyline = ? where id = ?", crypto.encrypt((String) row[1]), row[0]);
        }
        if (!plain.isEmpty()) {
            log.info("평문 일자 경로 {}건을 암호화했습니다", plain.size());
        }
    }

    private boolean tableExists(String name) {
        Integer count = jdbc.queryForObject(
            "select count(*) from information_schema.tables where lower(table_name) = ?", Integer.class, name);
        return count != null && count > 0;
    }
}
