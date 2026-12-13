package com.ourtoday.api.location;

import com.ourtoday.api.auth.JwtTokenProvider;
import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.push.FakePushSender;
import com.ourtoday.api.push.MutableClock;
import com.ourtoday.api.push.PushPlatform;
import com.ourtoday.api.push.PushToken;
import com.ourtoday.api.push.PushTokenRepository;
import com.ourtoday.api.user.UserService;
import com.ourtoday.api.user.dto.UserUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 본인 경로 열람·삭제와 위치 동의 철회 (커플 여부와 무관) */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(MutableClock.Config.class)
class MyLocationFlowTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDate DAY = LocalDate.of(2026, 11, 20);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired JwtTokenProvider tokenProvider;
    @Autowired PushTokenRepository pushTokenRepository;
    @Autowired LocationPointRepository pointRepository;
    @Autowired LocationDailyRepository dailyRepository;
    @Autowired LocationShareRepository shareRepository;
    @Autowired LocationShareEventRepository eventRepository;
    @Autowired PreciseRequestRepository preciseRepository;
    @Autowired LocationAccessLogRepository accessLogRepository;
    @Autowired LocationNoticeRepository noticeRepository;
    @Autowired FakePushSender pushSender;
    @Autowired MutableClock clock;

    UUID meId;
    UUID partnerId;
    String me;
    String partner;

    @BeforeEach
    void setUp() {
        pushSender.reset();
        clock.reset();
        meId = newUser("민지");
        partnerId = newUser("지호");
        coupleService.join(partnerId, coupleService.createInvite(meId).inviteCode());
        me = "Bearer " + tokenProvider.generateAccessToken(meId);
        partner = "Bearer " + tokenProvider.generateAccessToken(partnerId);
        pushTokenRepository.save(PushToken.create(partnerId, "partner-tok-" + partnerId, PushPlatform.ANDROID));
    }

    @Test
    void 내_요약이_있으면_요약을_준다() throws Exception {
        Instant at = DAY.atTime(10, 0).atZone(KST).toInstant();
        dailyRepository.save(LocationDaily.of(meId, coupleService.getConnectedCoupleId(meId),
            DAY, 50, at, at.plusSeconds(3600), "37.1,127.1;37.2,127.2"));
        save(meId, 1, 1, DAY.atTime(10, 0));

        mvc.perform(get("/api/v1/location/my-track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pointCount").value(50))
            .andExpect(jsonPath("$.path.length()").value(2));
    }

    @Test
    void 요약이_없으면_내_원본을_KST_경계로_준다() throws Exception {
        save(meId, 9.0, 9.0, DAY.minusDays(1).atTime(23, 59));
        save(meId, 37.1, 127.1, DAY.atTime(0, 0));
        save(meId, 37.2, 127.2, DAY.atTime(23, 59));
        save(meId, 8.0, 8.0, DAY.plusDays(1).atTime(0, 0));
        save(partnerId, 7.0, 7.0, DAY.atTime(12, 0));

        mvc.perform(get("/api/v1/location/my-track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(jsonPath("$.pointCount").value(2))
            .andExpect(jsonPath("$.path[0].lat").value(37.1))
            .andExpect(jsonPath("$.path[1].lat").value(37.2));
    }

    @Test
    void 해제후에도_이전_커플의_내_요약을_본다() throws Exception {
        Instant at = DAY.atTime(10, 0).atZone(KST).toInstant();
        dailyRepository.save(LocationDaily.of(meId, coupleService.getConnectedCoupleId(meId),
            DAY, 3, at, at.plusSeconds(60), "37.1,127.1;37.2,127.2"));
        coupleService.breakUp(partnerId);

        mvc.perform(get("/api/v1/location/my-track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pointCount").value(3));
        mvc.perform(get("/api/v1/location/notices").header("Authorization", me)).andExpect(status().isOk());
    }

    @Test
    void 날짜_목록은_요약과_원본의_합집합_오름차순() throws Exception {
        Instant at = DAY.atTime(10, 0).atZone(KST).toInstant();
        dailyRepository.save(LocationDaily.of(meId, null, DAY.plusDays(2), 3, at, at, "37.1,127.1"));
        dailyRepository.save(LocationDaily.of(meId, null, DAY, 3, at, at, "37.1,127.1"));
        save(meId, 1, 1, DAY.atTime(5, 0));
        save(meId, 1, 1, DAY.minusDays(3).atTime(0, 30));
        save(meId, 1, 1, DAY.plusDays(40).atTime(1, 0));
        save(partnerId, 1, 1, DAY.plusDays(1).atTime(1, 0));

        mvc.perform(get("/api/v1/location/my-track/dates").param("from", "2026-11-01").param("to", "2026-12-10")
                .header("Authorization", me))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.dates.length()").value(3))
            .andExpect(jsonPath("$.dates[0]").value("2026-11-17"))
            .andExpect(jsonPath("$.dates[1]").value("2026-11-20"))
            .andExpect(jsonPath("$.dates[2]").value("2026-11-22"));
    }

    @Test
    void 날짜_범위가_잘못되면_400() throws Exception {
        mvc.perform(get("/api/v1/location/my-track/dates").param("from", "2026-12-10").param("to", "2026-11-01")
                .header("Authorization", me))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/v1/location/my-track/dates").param("from", "2025-01-01").param("to", "2026-12-10")
                .header("Authorization", me))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/location/my-track/dates").param("from", "2025-12-10").param("to", "2026-12-10")
                .header("Authorization", me))
            .andExpect(status().isOk());
    }

    @Test
    void 하루치만_삭제() throws Exception {
        Instant at = DAY.atTime(10, 0).atZone(KST).toInstant();
        dailyRepository.save(LocationDaily.of(meId, null, DAY, 3, at, at, "37.1,127.1"));
        dailyRepository.save(LocationDaily.of(meId, null, DAY.plusDays(1), 3, at, at, "37.1,127.1"));
        save(meId, 1, 1, DAY.atTime(5, 0));
        save(meId, 1, 1, DAY.plusDays(1).atTime(5, 0));
        save(partnerId, 1, 1, DAY.atTime(5, 0));

        mvc.perform(delete("/api/v1/location/my-track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(status().isNoContent());

        assertThat(dailyRepository.findAll()).hasSize(1).allMatch(d -> d.getDate().equals(DAY.plusDays(1)));
        assertThat(pointRepository.findAll()).hasSize(2);
        assertThat(pointRepository.findAll().stream().filter(p -> p.getUserId().equals(meId))).hasSize(1);
    }

    @Test
    void 전체_삭제는_내_것만() throws Exception {
        Instant at = DAY.atTime(10, 0).atZone(KST).toInstant();
        dailyRepository.save(LocationDaily.of(meId, null, DAY, 3, at, at, "37.1,127.1"));
        dailyRepository.save(LocationDaily.of(partnerId, null, DAY, 3, at, at, "37.1,127.1"));
        save(meId, 1, 1, DAY.atTime(5, 0));
        save(partnerId, 1, 1, DAY.atTime(5, 0));

        mvc.perform(delete("/api/v1/location/my-track/all").header("Authorization", me))
            .andExpect(status().isNoContent());

        assertThat(dailyRepository.findAll()).extracting(LocationDaily::getUserId).containsExactly(partnerId);
        assertThat(pointRepository.findAll()).extracting(LocationPoint::getUserId).containsExactly(partnerId);
    }

    @Test
    void date가_없거나_비면_400이고_아무것도_안_지운다() throws Exception {
        save(meId, 1, 1, DAY.atTime(5, 0));

        mvc.perform(delete("/api/v1/location/my-track").header("Authorization", me))
            .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/v1/location/my-track").param("date", "").header("Authorization", me))
            .andExpect(status().isBadRequest());

        assertThat(pointRepository.findAll()).hasSize(1);
    }

    @Test
    void 철회하면_내_위치_데이터를_모두_지우고_상대_확인자료는_남긴다() throws Exception {
        toggle(me, true);
        Instant at = DAY.atTime(10, 0).atZone(KST).toInstant();
        save(meId, 1, 1, DAY.atTime(5, 0));
        dailyRepository.save(LocationDaily.of(meId, null, DAY, 3, at, at, "37.1,127.1"));
        accessLogRepository.save(LocationAccessLog.of(partnerId, meId, AccessKind.COARSE, at));
        accessLogRepository.save(LocationAccessLog.of(meId, partnerId, AccessKind.COARSE, at));
        noticeRepository.save(LocationNotice.of(meId, at, at, "통보"));
        noticeRepository.save(LocationNotice.of(partnerId, at, at, "통보"));
        // 상대가 나에게 정밀 요청 중 (나는 대상)
        mvc.perform(post("/api/v1/location/precise").header("Authorization", partner)).andExpect(status().isNoContent());
        pushSender.reset();

        mvc.perform(delete("/api/v1/location/consent").header("Authorization", me))
            .andExpect(status().isNoContent());

        assertThat(pointRepository.findAll().stream().filter(p -> p.getUserId().equals(meId))).isEmpty();
        assertThat(dailyRepository.findAll()).isEmpty();
        assertThat(shareRepository.findById(meId)).isEmpty();
        assertThat(eventRepository.findAll().stream().filter(e -> e.getUserId().equals(meId))).isEmpty();
        assertThat(preciseRepository.findAll()).isEmpty();
        assertThat(accessLogRepository.findAll())
            .extracting(LocationAccessLog::getViewerId).containsExactly(meId);
        assertThat(noticeRepository.findAll()).extracting(LocationNotice::getUserId).containsExactly(partnerId);
        assertThat(pushSender.sentData()).hasSize(1);
        assertThat(pushSender.sentData().get(0).push().type()).isEqualTo("location_precise_off");
        assertThat(pushSender.sentData().get(0).token()).isEqualTo("partner-tok-" + partnerId);
        // 철회 후 공유 상태는 꺼짐
        mvc.perform(get("/api/v1/location/sharing").header("Authorization", me))
            .andExpect(jsonPath("$.mine").value(false));
    }

    @Test
    void 정밀_요청이_없으면_푸시_없음() throws Exception {
        mvc.perform(delete("/api/v1/location/consent").header("Authorization", me))
            .andExpect(status().isNoContent());
        assertThat(pushSender.sentData()).isEmpty();
    }

    @Test
    void 커플이_아니어도_본인_API를_쓸_수_있다() throws Exception {
        UUID soloId = newUser("서연");
        String solo = "Bearer " + tokenProvider.generateAccessToken(soloId);
        save(soloId, 1, 1, DAY.atTime(5, 0));

        mvc.perform(get("/api/v1/location/my-track").param("date", "2026-11-20").header("Authorization", solo))
            .andExpect(status().isOk()).andExpect(jsonPath("$.pointCount").value(1));
        mvc.perform(get("/api/v1/location/notices").header("Authorization", solo)).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/location/consent").header("Authorization", solo)).andExpect(status().isNoContent());
        assertThat(pointRepository.findAll().stream().filter(p -> p.getUserId().equals(soloId))).isEmpty();
        // 상대 경로 API 는 여전히 커플 필수
        mvc.perform(get("/api/v1/location/track").param("date", "2026-11-20").header("Authorization", solo))
            .andExpect(status().isForbidden());
    }

    private void save(UUID userId, double lat, double lng, LocalDateTime kst) {
        pointRepository.save(LocationPoint.of(userId, lat, lng, null, kst.atZone(KST).toInstant(), PointSource.COARSE));
    }

    private void toggle(String token, boolean enabled) throws Exception {
        mvc.perform(put("/api/v1/location/sharing").header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":" + enabled + ",\"termsAgreed\":true,\"ageConfirmed\":true}"))
            .andExpect(status().isOk());
    }

    private UUID newUser(String nickname) {
        UUID id = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        userService.updateMe(id, new UserUpdateRequest(nickname, null));
        return id;
    }
}
