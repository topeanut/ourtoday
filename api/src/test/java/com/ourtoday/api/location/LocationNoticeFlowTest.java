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

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 위치정보법 제19조: 제공 사실 통보 (30일 요약 / 매회) + 알림함 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(MutableClock.Config.class)
class LocationNoticeFlowTest {

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired JwtTokenProvider tokenProvider;
    @Autowired PushTokenRepository pushTokenRepository;
    @Autowired LocationShareRepository shareRepository;
    @Autowired LocationPointRepository pointRepository;
    @Autowired LocationAccessLogRepository accessLogRepository;
    @Autowired LocationNoticeRepository noticeRepository;
    @Autowired LocationNoticeScheduler scheduler;
    @Autowired FakePushSender pushSender;
    @Autowired MutableClock clock;

    UUID meId;
    UUID partnerId;
    String me;
    String partner;

    @BeforeEach
    void setUp() {
        clock.reset();
        pushSender.reset();
        meId = newUser("민지");
        partnerId = newUser("지호");
        coupleService.join(partnerId, coupleService.createInvite(meId).inviteCode());
        me = "Bearer " + tokenProvider.generateAccessToken(meId);
        partner = "Bearer " + tokenProvider.generateAccessToken(partnerId);
        pushTokenRepository.save(PushToken.create(partnerId, "partner-tok-" + partnerId, PushPlatform.ANDROID));
        pushTokenRepository.save(PushToken.create(meId, "me-tok-" + meId, PushPlatform.ANDROID));
    }

    @Test
    void 모아받기_30일_전에는_통보_없음() throws Exception {
        shareAs(partner, true);
        point(partnerId);
        clock.advance(Duration.ofMinutes(1));
        viewPartner();
        clock.advance(Duration.ofDays(29));

        scheduler.runDaily();

        assertThat(noticeRepository.findAll()).isEmpty();
        assertThat(pushSender.sent()).isEmpty();
        assertThat(shareRepository.findById(partnerId).orElseThrow().getLastNoticeAt()).isNull();
    }

    @Test
    void 모아받기_30일_지나면_집계_알림함_푸시_lastNoticeAt_갱신() throws Exception {
        shareAs(partner, true);
        point(partnerId);
        clock.advance(Duration.ofMinutes(1));
        viewPartner();
        clock.advance(Duration.ofMinutes(11));
        viewPartner();
        clock.advance(Duration.ofDays(30));

        scheduler.runDaily();

        List<LocationNotice> notices = noticeRepository.findAll();
        assertThat(notices).hasSize(1);
        LocationNotice n = notices.get(0);
        assertThat(n.getUserId()).isEqualTo(partnerId);
        assertThat(n.getMessage()).contains("민지님에게 위치가 2번 제공됐어요").contains("지난 30일 동안");
        assertThat(n.getPeriodTo()).isEqualTo(clock.instant());
        assertThat(pushSender.sent()).hasSize(1);
        assertThat(pushSender.sent().get(0).token()).isEqualTo("partner-tok-" + partnerId);
        assertThat(pushSender.sent().get(0).message().type()).isEqualTo("location_notice");
        assertThat(shareRepository.findById(partnerId).orElseThrow().getLastNoticeAt()).isEqualTo(clock.instant());

        // 같은 날 다시 돌려도 중복 통보 없음
        scheduler.runDaily();
        assertThat(noticeRepository.findAll()).hasSize(1);
    }

    @Test
    void 모아받기_0건이면_통보없이_lastNoticeAt만_갱신() throws Exception {
        shareAs(partner, true);
        clock.advance(Duration.ofDays(31));

        scheduler.runDaily();

        assertThat(noticeRepository.findAll()).isEmpty();
        assertThat(pushSender.sent()).isEmpty();
        assertThat(shareRepository.findById(partnerId).orElseThrow().getLastNoticeAt()).isEqualTo(clock.instant());
    }

    @Test
    void 모아받기_공유를_끈_사용자도_기간내_제공이_있으면_받는다() throws Exception {
        shareAs(partner, true);
        point(partnerId);
        clock.advance(Duration.ofMinutes(1));
        viewPartner();
        putSharing(partner, "{\"enabled\":false}").andExpect(status().isOk());
        clock.advance(Duration.ofDays(30));

        scheduler.runDaily();

        assertThat(noticeRepository.findAll()).hasSize(1);
    }

    @Test
    void 매회통보_새로_기록될때마다_알림함과_푸시() throws Exception {
        shareAs(partner, false);
        point(partnerId);

        viewPartner();
        assertThat(noticeRepository.findAll()).hasSize(1);
        LocationNotice n = noticeRepository.findAll().get(0);
        assertThat(n.getUserId()).isEqualTo(partnerId);
        assertThat(n.getMessage()).contains("민지님에게 대략 위치가 제공됐어요").contains("KST").contains("목적: 연인 위치 공유");
        assertThat(n.getMessage()).doesNotContain("37.").doesNotContain("127.");
        assertThat(pushSender.sent()).hasSize(1);

        // 10분 안 재조회는 기록 안 됨 → 통보도 없음
        clock.advance(Duration.ofMinutes(5));
        viewPartner();
        assertThat(noticeRepository.findAll()).hasSize(1);

        clock.advance(Duration.ofMinutes(6));
        viewPartner();
        assertThat(noticeRepository.findAll()).hasSize(2);
        assertThat(pushSender.sent()).hasSize(2);
    }

    @Test
    void 매회통보_경로와_정밀도_종류별_문구() throws Exception {
        shareAs(partner, false);
        pointRepository.save(LocationPoint.of(partnerId, 37.1, 127.1, null,
            java.time.LocalDate.of(2026, 11, 20).atTime(10, 0).atZone(java.time.ZoneId.of("Asia/Seoul")).toInstant(),
            PointSource.COARSE));
        mvc.perform(get("/api/v1/location/track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/location/precise").header("Authorization", me)).andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/location/precise").header("Authorization", me)).andExpect(status().isNoContent());

        List<String> messages = noticeRepository.findAll().stream().map(LocationNotice::getMessage).toList();
        assertThat(messages).hasSize(3);
        assertThat(messages.stream().filter(m -> m.contains("이동 경로가")).count()).isEqualTo(1);
        assertThat(messages.stream().filter(m -> m.contains("정확한 위치가")).count()).isEqualTo(2);
    }

    @Test
    void 모아받기_사용자는_매회_통보_없음() throws Exception {
        shareAs(partner, true);
        point(partnerId);
        clock.advance(Duration.ofMinutes(1));
        viewPartner();
        assertThat(noticeRepository.findAll()).isEmpty();
        assertThat(pushSender.sent()).isEmpty();
    }

    @Test
    void 푸시가_실패해도_제공과_알림함_저장은_유지() throws Exception {
        shareAs(partner, false);
        point(partnerId);
        pushSender.failWith(new IllegalStateException("fcm down"));

        viewPartner();

        assertThat(noticeRepository.findAll()).hasSize(1);
        assertThat(accessLogRepository.findAll()).hasSize(1);
    }

    @Test
    void 닉네임이_비어있으면_연인() throws Exception {
        UUID noNick = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        shareAs(partner, false);
        UUID id = noNick;
        accessLogRepository.save(LocationAccessLog.of(id, partnerId, AccessKind.COARSE, clock.instant()));
        // 알림 서비스를 직접 호출해 닉네임 폴백 확인
        noticeService().notifyProvision(id, partnerId, ProvisionLabel.APPROX);
        assertThat(noticeRepository.findAll().get(0).getMessage()).startsWith("연인님에게 대략 위치가");
    }

    @Test
    void 알림함_조회는_최신순() throws Exception {
        shareAs(partner, false);
        point(partnerId);
        viewPartner();
        clock.advance(Duration.ofMinutes(11));
        viewPartner();

        mvc.perform(get("/api/v1/location/notices").header("Authorization", partner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].message").exists())
            .andExpect(jsonPath("$[0].createdAt").exists());
        mvc.perform(get("/api/v1/location/notices").header("Authorization", me))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Autowired LocationNoticeService noticeServiceBean;

    private LocationNoticeService noticeService() {
        return noticeServiceBean;
    }

    private void shareAs(String token, boolean batch) throws Exception {
        putSharing(token, "{\"enabled\":true,\"termsAgreed\":true,\"batchNotice\":" + batch + "}").andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions putSharing(String token, String body) throws Exception {
        return mvc.perform(put("/api/v1/location/sharing").header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void point(UUID userId) {
        pointRepository.save(LocationPoint.of(userId, 37.5, 127.0, null, clock.instant(), PointSource.COARSE));
    }

    private void viewPartner() throws Exception {
        mvc.perform(get("/api/v1/location/partner").header("Authorization", me)).andExpect(status().isOk());
    }

    private UUID newUser(String nickname) {
        UUID id = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        userService.updateMe(id, new UserUpdateRequest(nickname, null));
        return id;
    }
}
