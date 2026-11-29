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
 * 시작 시: 평문으로 저장돼 있던 위치 데이터를 암호화로 옮긴다 (여러 번 돌아도 안전).
 * <ul>
 *   <li>이전 평문 테이블 location_points 가 있으면 행을 암호화 테이블로 옮기고 삭제</li>
 *   <li>location_daily 의 평문 polyline 을 암호문으로 교체</li>
 *   <li>posts·calendar_memos 의 평문 장소 컬럼(place_lat/place_lng/place_name) 값을 place_*_enc 로 옮기고 비움</li>
 * </ul>
 * 단계마다 따로 트랜잭션으로 돌고, 실패해도 서버 기동은 막지 않는다 (시작 이벤트 예외는 앱을 종료시키므로).
 * 데이터를 지우기 전에 옮기므로 실패하면 다음 시작 때 다시 시도된다. 좌표 값은 로그에 남기지 않는다 (건수만)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocationEncryptionMigrator {

    private static final String LEGACY_POINTS = "location_points";
    private static final List<String> PLACE_TABLES = List.of("posts", "calendar_memos");

    private final JdbcTemplate jdbc;
    private final LocationPointRepository pointRepository;
    private final LocationCrypto crypto;
    private final TransactionTemplate tx;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        migrate();
    }

    public void migrate() {
        step("평문 위치 포인트 이전", this::migrateLegacyPoints);
        step("평문 일자 경로 암호화", this::encryptPlainPolylines);
        for (String table : PLACE_TABLES) {
            step(table + " 평문 장소 이전", () -> migratePlainPlaces(table));
        }
    }

    private void step(String name, Runnable work) {
        try {
            tx.executeWithoutResult(status -> work.run());
        } catch (RuntimeException e) {
            log.error("위치 암호화 이전 실패 ({}) — 서버는 계속 동작, 다음 시작 때 재시도", name, e);
        }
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

    /** 평문 컬럼이 남아 있는 (배포 전부터 있던) DB 에서만 동작. 새 DB 에는 평문 컬럼이 없다 */
    private void migratePlainPlaces(String table) {
        if (!columnExists(table, "place_lat") || !columnExists(table, "place_lng") || !columnExists(table, "place_name")) {
            return;
        }
        List<Object[]> plain = new ArrayList<>();
        jdbc.query("select id, place_lat, place_lng, place_name from " + table
                + " where place_lat is not null or place_lng is not null or place_name is not null",
            rs -> {
                plain.add(new Object[]{rs.getObject("id", UUID.class),
                    rs.getObject("place_lat"), rs.getObject("place_lng"), rs.getString("place_name")});
            });
        for (Object[] row : plain) {
            jdbc.update("update " + table + " set place_lat_enc = ?, place_lng_enc = ?, place_name_enc = ?,"
                    + " place_lat = null, place_lng = null, place_name = null where id = ?",
                encryptNumber(row[1]), encryptNumber(row[2]), row[3] == null ? null : crypto.encrypt((String) row[3]),
                row[0]);
        }
        if (!plain.isEmpty()) {
            log.info("{} 평문 장소 {}건을 암호화해 옮겼습니다", table, plain.size());
        }
    }

    private String encryptNumber(Object value) {
        return value == null ? null : crypto.encrypt(Double.toString(((Number) value).doubleValue()));
    }

    private boolean tableExists(String name) {
        Integer count = jdbc.queryForObject(
            "select count(*) from information_schema.tables where lower(table_name) = ?", Integer.class, name);
        return count != null && count > 0;
    }

    private boolean columnExists(String table, String column) {
        Integer count = jdbc.queryForObject(
            "select count(*) from information_schema.columns where lower(table_name) = ? and lower(column_name) = ?",
            Integer.class, table, column);
        return count != null && count > 0;
    }
}
