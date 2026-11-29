package com.ourtoday.api.location;

import com.ourtoday.api.auth.JwtProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 위치 좌표·경로가 DB 에 평문으로 남지 않는지, 키 표시·이전이 동작하는지 */
@SpringBootTest
@Transactional
class LocationEncryptionTest {

    @Autowired LocationCrypto crypto;
    @Autowired LocationPointRepository pointRepository;
    @Autowired LocationDailyRepository dailyRepository;
    @Autowired JdbcTemplate jdbc;

    @Test
    void 암호화하면_원문이_보이지_않고_복호화하면_돌아온다() {
        String enc = crypto.encrypt("37.5665");
        assertThat(enc).startsWith("enc:").doesNotContain("37.5665");
        assertThat(crypto.decrypt(enc)).isEqualTo("37.5665");
        // 같은 값도 매번 다른 암호문(IV 랜덤)
        assertThat(crypto.encrypt("37.5665")).isNotEqualTo(enc);
    }

    @Test
    void 평문은_그대로_돌려준다_이전_데이터_호환() {
        assertThat(crypto.decrypt("37.1,127.1")).isEqualTo("37.1,127.1");
    }

    @Test
    void 변조된_암호문은_거부한다() {
        String enc = crypto.encrypt("37.5665");
        String tampered = enc.substring(0, enc.length() - 2) + (enc.endsWith("A") ? "BB" : "AA");
        assertThatThrownBy(() -> crypto.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 전용키가_있으면_그_키로_잠그고_파생키_데이터도_푼다() {
        JwtProperties jwt = new JwtProperties("dev_only_change_me_minimum_32_chars_for_hs256_algorithm_padding", 1, 1);
        LocationCrypto derivedOnly = new LocationCrypto("", jwt);
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        LocationCrypto withKey = new LocationCrypto(key, jwt);

        String old = derivedOnly.encrypt("127.0");
        assertThat(old).startsWith("enc:j1:");
        assertThat(withKey.encrypt("127.0")).startsWith("enc:k1:");
        assertThat(withKey.decrypt(old)).isEqualTo("127.0");
    }

    @Test
    void 포인트_좌표는_DB에_암호문으로_저장된다() {
        UUID userId = UUID.randomUUID();
        LocationPoint saved = pointRepository.saveAndFlush(
            LocationPoint.of(userId, 37.5665, 126.978, 5.0, Instant.now(), PointSource.PRECISE));

        String rawLat = jdbc.queryForObject("select lat from location_points_enc where id = ?", String.class, saved.getId());
        String rawLng = jdbc.queryForObject("select lng from location_points_enc where id = ?", String.class, saved.getId());
        assertThat(rawLat).startsWith("enc:").doesNotContain("37.5665");
        assertThat(rawLng).startsWith("enc:").doesNotContain("126.978");

        LocationPoint read = pointRepository.findTopByUserIdOrderByCapturedAtDesc(userId).orElseThrow();
        assertThat(read.getLat()).isEqualTo(37.5665);
        assertThat(read.getLng()).isEqualTo(126.978);
    }

    @Test
    void 일자_경로는_DB에_암호문으로_저장된다() {
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();
        LocationDaily saved = dailyRepository.saveAndFlush(
            LocationDaily.of(userId, UUID.randomUUID(), LocalDate.of(2026, 11, 20), 2, now, now, "37.1,127.1;37.2,127.2"));

        String raw = jdbc.queryForObject("select polyline from location_daily where id = ?", String.class, saved.getId());
        assertThat(raw).startsWith("enc:").doesNotContain("37.1");
        assertThat(dailyRepository.findById(saved.getId()).orElseThrow().getPolyline()).isEqualTo("37.1,127.1;37.2,127.2");
    }
}
