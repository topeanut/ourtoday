package com.ourtoday.api.location;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 클래스 레벨 @Transactional 없음 — H2 는 create/drop table(DDL)에서 즉시 커밋해 롤백이 듣지 않으므로
 * 직접 만든 데이터는 finally 에서 지운다 (다른 테스트 오염 방지)
 */
@SpringBootTest
class LocationEncryptionMigratorTest {

    @Autowired LocationEncryptionMigrator migrator;
    @Autowired LocationPointRepository pointRepository;
    @Autowired LocationDailyRepository dailyRepository;
    @Autowired JdbcTemplate jdbc;

    @Test
    void 이전_평문_테이블과_평문_경로를_암호화해_옮긴다() {
        UUID userId = UUID.randomUUID();
        UUID dailyId = UUID.randomUUID();
        try {
            jdbc.execute("create table location_points (id uuid primary key, user_id uuid not null,"
                + " lat double precision not null, lng double precision not null, accuracy double precision,"
                + " captured_at timestamp with time zone not null, source varchar(20) not null,"
                + " created_at timestamp with time zone not null)");
            jdbc.update("insert into location_points values (?, ?, 37.5, 127.0, 10.0, current_timestamp, 'COARSE', current_timestamp)",
                UUID.randomUUID(), userId);
            jdbc.update("insert into location_daily (id, user_id, couple_id, date, point_count, first_at, last_at, polyline)"
                + " values (?, ?, null, ?, 1, current_timestamp, current_timestamp, '37.5,127.0')",
                dailyId, userId, LocalDate.of(2026, 11, 1));

            migrator.migrate();

            Integer legacy = jdbc.queryForObject(
                "select count(*) from information_schema.tables where lower(table_name) = 'location_points'", Integer.class);
            assertThat(legacy).isZero();
            LocationPoint moved = pointRepository.findTopByUserIdOrderByCapturedAtDesc(userId).orElseThrow();
            assertThat(moved.getLat()).isEqualTo(37.5);
            assertThat(moved.getLng()).isEqualTo(127.0);
            assertThat(moved.getSource()).isEqualTo(PointSource.COARSE);
            String rawLat = jdbc.queryForObject("select lat from location_points_enc where id = ?", String.class, moved.getId());
            assertThat(rawLat).startsWith("enc:");

            String rawPolyline = jdbc.queryForObject("select polyline from location_daily where id = ?", String.class, dailyId);
            assertThat(rawPolyline).startsWith("enc:").doesNotContain("37.5");
            assertThat(dailyRepository.findById(dailyId).orElseThrow().getPolyline()).isEqualTo("37.5,127.0");

            migrator.migrate(); // 두 번 돌려도 안전 (이미 옮겼고 이미 암호화됨)
            assertThat(jdbc.queryForObject("select polyline from location_daily where id = ?", String.class, dailyId))
                .isEqualTo(rawPolyline);
        } finally {
            jdbc.execute("drop table if exists location_points");
            jdbc.update("delete from location_points_enc where user_id = ?", userId);
            jdbc.update("delete from location_daily where id = ?", dailyId);
        }
    }
}
