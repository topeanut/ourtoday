package com.ourtoday.api.location;

import com.ourtoday.api.calendar.CalendarMemoService;
import com.ourtoday.api.calendar.dto.CalendarMemoCreateRequest;
import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.post.PostService;
import com.ourtoday.api.post.dto.PostCreateRequest;
import com.ourtoday.api.user.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 게시글·캘린더 메모에 첨부한 장소(좌표·장소명)가 DB 에 평문으로 남지 않는지, 이전 평문 값이 옮겨지는지.
 * 클래스 레벨 @Transactional 없음 — H2 는 DDL(alter table)에서 즉시 커밋하므로 finally/AfterEach 에서 직접 정리
 */
@SpringBootTest
class PlaceEncryptionTest {

    @Autowired PostService postService;
    @Autowired CalendarMemoService memoService;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired LocationEncryptionMigrator migrator;
    @Autowired JdbcTemplate jdbc;

    UUID meId;
    UUID partnerId;
    UUID coupleId;

    @BeforeEach
    void setUp() {
        meId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        partnerId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        coupleService.join(partnerId, coupleService.createInvite(meId).inviteCode());
        coupleId = coupleService.getConnectedCoupleId(meId);
    }

    @AfterEach
    void tearDown() {
        for (String table : List.of("posts", "calendar_memos")) {
            jdbc.execute("alter table " + table + " drop column if exists place_lat");
            jdbc.execute("alter table " + table + " drop column if exists place_lng");
            jdbc.execute("alter table " + table + " drop column if exists place_name");
        }
        jdbc.update("delete from post_images where post_id in (select id from posts where couple_id = ?)", coupleId);
        jdbc.update("delete from posts where couple_id = ?", coupleId);
        jdbc.update("delete from calendar_memos where couple_id = ?", coupleId);
    }

    @Test
    void 새_게시글_장소는_암호문으로_저장된다() {
        UUID postId = postService.create(meId, new PostCreateRequest("성수 데이트", today(), List.of(),
            new com.ourtoday.api.post.dto.PlaceLocation(37.5447, 127.0558, "성수동 카페"))).id();

        Map<String, Object> raw = jdbc.queryForMap(
            "select place_lat_enc, place_lng_enc, place_name_enc from posts where id = ?", postId);
        assertThat(raw.values()).allSatisfy(v -> assertThat((String) v).startsWith("enc:"));
        assertThat(raw.values().toString()).doesNotContain("37.5447").doesNotContain("성수동");

        var read = postService.get(meId, postId);
        assertThat(read.location().lat()).isEqualTo(37.5447);
        assertThat(read.location().placeName()).isEqualTo("성수동 카페");
    }

    @Test
    void 새_메모_장소는_암호문으로_저장된다() {
        UUID memoId = memoService.create(meId, new CalendarMemoCreateRequest(today(), "기념일", null, null,
            new com.ourtoday.api.calendar.dto.PlaceLocation(37.1, 127.1, "우리 집"))).id();

        String rawName = jdbc.queryForObject("select place_name_enc from calendar_memos where id = ?", String.class, memoId);
        assertThat(rawName).startsWith("enc:").doesNotContain("우리 집");
        String rawLat = jdbc.queryForObject("select place_lat_enc from calendar_memos where id = ?", String.class, memoId);
        assertThat(rawLat).startsWith("enc:");
    }

    @Test
    void 이전_평문_장소를_암호화해_옮기고_평문은_비운다() {
        UUID postId = postService.create(meId, new PostCreateRequest("예전 기록", today(), List.of(), null)).id();
        UUID memoId = memoService.create(meId, new CalendarMemoCreateRequest(today(), "예전 메모", null, null, null)).id();
        // 배포 전 스키마 흉내: 평문 컬럼에 값이 있고 암호문 컬럼은 비어 있음
        for (String table : List.of("posts", "calendar_memos")) {
            jdbc.execute("alter table " + table + " add column if not exists place_lat double precision");
            jdbc.execute("alter table " + table + " add column if not exists place_lng double precision");
            jdbc.execute("alter table " + table + " add column if not exists place_name varchar(100)");
        }
        jdbc.update("update posts set place_lat = 37.5, place_lng = 127.0, place_name = '홍대입구' where id = ?", postId);
        jdbc.update("update calendar_memos set place_lat = 35.1, place_lng = 129.0, place_name = '해운대' where id = ?", memoId);

        migrator.migrate();

        Map<String, Object> post = jdbc.queryForMap(
            "select place_lat, place_lng, place_name, place_lat_enc, place_name_enc from posts where id = ?", postId);
        assertThat(post.get("place_lat")).isNull();
        assertThat(post.get("place_lng")).isNull();
        assertThat(post.get("place_name")).isNull();
        assertThat((String) post.get("place_name_enc")).startsWith("enc:").doesNotContain("홍대");
        var read = postService.get(meId, postId);
        assertThat(read.location().lat()).isEqualTo(37.5);
        assertThat(read.location().placeName()).isEqualTo("홍대입구");

        Map<String, Object> memo = jdbc.queryForMap(
            "select place_lat, place_name, place_lat_enc from calendar_memos where id = ?", memoId);
        assertThat(memo.get("place_lat")).isNull();
        assertThat(memo.get("place_name")).isNull();
        assertThat((String) memo.get("place_lat_enc")).startsWith("enc:");

        String before = (String) post.get("place_name_enc");
        migrator.migrate(); // 다시 돌려도 이미 옮긴 값은 그대로
        assertThat(jdbc.queryForObject("select place_name_enc from posts where id = ?", String.class, postId))
            .isEqualTo(before);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Seoul"));
    }
}
