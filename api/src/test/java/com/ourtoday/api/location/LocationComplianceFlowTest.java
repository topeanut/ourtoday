package com.ourtoday.api.location;

import com.ourtoday.api.auth.JwtTokenProvider;
import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.push.MutableClock;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 위치정보법 요건: 약관 동의 저장, 제공사실 확인자료 기록·중복 제거·1년 보관 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(MutableClock.Config.class)
class LocationComplianceFlowTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDate DAY = LocalDate.of(2026, 11, 20);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired JwtTokenProvider tokenProvider;
    @Autowired LocationShareRepository shareRepository;
    @Autowired LocationPointRepository pointRepository;
    @Autowired LocationAccessLogRepository accessLogRepository;
    @Autowired LocationCleanupScheduler cleanupScheduler;
    @Autowired LocationNoticeRepository noticeRepository;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired MutableClock clock;

    UUID meId;
    UUID partnerId;
    String me;
    String partner;

    @BeforeEach
    void setUp() {
        clock.reset();
        meId = newUser("민지");
        partnerId = newUser("지호");
        coupleService.join(partnerId, coupleService.createInvite(meId).inviteCode());
        me = "Bearer " + tokenProvider.generateAccessToken(meId);
        partner = "Bearer " + tokenProvider.generateAccessToken(partnerId);
    }

    @Test
    void 동의없이_켜면_400() throws Exception {
        put(me, "{\"enabled\":true}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        put(me, "{\"enabled\":true,\"termsAgreed\":false}").andExpect(status().isBadRequest());
        assertThat(shareRepository.findById(meId)).isEmpty();
    }

    @Test
    void 만14세_확인없이_켜면_400() throws Exception {
        put(me, "{\"enabled\":true,\"termsAgreed\":true}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        put(me, "{\"enabled\":true,\"termsAgreed\":true,\"ageConfirmed\":false}").andExpect(status().isBadRequest());
        assertThat(shareRepository.findById(meId)).isEmpty();
    }

    @Test
    void 동의없이_켜진_예전_공유는_공유로_보지_않는다() throws Exception {
        shareRepository.saveAndFlush(LocationShare.of(partnerId, true));
        point(partnerId);

        mvc.perform(get("/api/v1/location/partner").header("Authorization", me))
            .andExpect(status().isOk()).andExpect(jsonPath("$.partnerSharing").value(false));
        assertThat(accessLogRepository.findAll()).isEmpty();

        shareRepository.saveAndFlush(LocationShare.of(meId, true));
        mvc.perform(get("/api/v1/location/sharing").header("Authorization", me))
            .andExpect(jsonPath("$.mine").value(false)).andExpect(jsonPath("$.partner").value(false));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/v1/location/points").header("Authorization", me)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"points\":[{\"lat\":37.5,\"lng\":127.0,\"capturedAt\":\"" + clock.instant() + "\",\"source\":\"COARSE\"}]}"))
            .andExpect(status().isForbidden());

        // 다시 켜면(동의 포함) 정상 공유
        put(me, "{\"enabled\":true,\"termsAgreed\":true,\"ageConfirmed\":true}").andExpect(status().isOk())
            .andExpect(jsonPath("$.mine").value(true));
    }

    @Test
    void 알림은_1년이_지나면_삭제된다() {
        var now = clock.instant();
        var old = noticeRepository.saveAndFlush(LocationNotice.of(meId, null, null, "오래된 알림"));
        var fresh = noticeRepository.saveAndFlush(LocationNotice.of(meId, null, null, "최근 알림"));
        jdbc.update("update location_notices set created_at = ? where id = ?",
            java.sql.Timestamp.from(now.minus(Duration.ofDays(366))), old.getId());
        jdbc.update("update location_notices set created_at = ? where id = ?",
            java.sql.Timestamp.from(now.minus(Duration.ofDays(364))), fresh.getId());

        cleanupScheduler.deleteExpiredPoints();

        assertThat(noticeRepository.findAll()).extracting(LocationNotice::getMessage).containsExactly("최근 알림");
    }

    @Test
    void 동의하고_켜면_동의정보가_저장된다() throws Exception {
        put(me, "{\"enabled\":true,\"termsAgreed\":true,\"ageConfirmed\":true,\"batchNotice\":true}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mine").value(true))
            .andExpect(jsonPath("$.batchNotice").value(true));

        LocationShare share = shareRepository.findById(meId).orElseThrow();
        assertThat(share.getTermsAgreedAt()).isEqualTo(clock.instant());
        assertThat(share.getTermsVersion()).isEqualTo(LocationShare.LOCATION_TERMS_VERSION);
        assertThat(share.getBatchNotice()).isTrue();
    }

    @Test
    void 끄는_건_동의없이_가능하고_다시_켜면_동의정보가_갱신된다() throws Exception {
        put(me, "{\"enabled\":true,\"termsAgreed\":true,\"ageConfirmed\":true,\"batchNotice\":true}").andExpect(status().isOk());
        put(me, "{\"enabled\":false}").andExpect(status().isOk());
        clock.advance(Duration.ofDays(1));
        put(me, "{\"enabled\":true,\"termsAgreed\":true,\"ageConfirmed\":true}").andExpect(status().isOk());

        LocationShare share = shareRepository.findById(meId).orElseThrow();
        assertThat(share.getTermsAgreedAt()).isEqualTo(clock.instant());
        assertThat(share.getBatchNotice()).isFalse();
    }

    @Test
    void 대략위치_조회는_COARSE_기록_10분_중복제거() throws Exception {
        share(partner);
        point(partnerId);

        viewPartner();
        assertThat(accessLogRepository.findAll()).hasSize(1);
        LocationAccessLog log = accessLogRepository.findAll().get(0);
        assertThat(log.getViewerId()).isEqualTo(meId);
        assertThat(log.getTargetId()).isEqualTo(partnerId);
        assertThat(log.getKind()).isEqualTo(AccessKind.COARSE);

        clock.advance(Duration.ofMinutes(5));
        viewPartner();
        assertThat(accessLogRepository.findAll()).hasSize(1);

        clock.advance(Duration.ofMinutes(6));
        viewPartner();
        assertThat(accessLogRepository.findAll()).hasSize(2);
    }

    @Test
    void 상대가_공유_안하거나_좌표없으면_기록_없음() throws Exception {
        point(partnerId);
        viewPartner();
        share(partner);
        pointRepository.deleteByUserId(partnerId);
        viewPartner();
        assertThat(accessLogRepository.findAll()).isEmpty();
    }

    @Test
    void 경로_조회는_점이_있을때만_COARSE_기록() throws Exception {
        share(partner);
        viewTrack();
        assertThat(accessLogRepository.findAll()).isEmpty();

        pointRepository.save(LocationPoint.of(partnerId, 37.1, 127.1, null,
            DAY.atTime(10, 0).atZone(KST).toInstant(), PointSource.COARSE));
        viewTrack();
        assertThat(accessLogRepository.findAll()).hasSize(1);
        assertThat(accessLogRepository.findAll().get(0).getKind()).isEqualTo(AccessKind.COARSE);
    }

    @Test
    void 확인자료는_1년이_지나면_삭제된다() {
        var now = clock.instant();
        accessLogRepository.save(LocationAccessLog.of(meId, partnerId, AccessKind.COARSE, now.minus(Duration.ofDays(366))));
        accessLogRepository.save(LocationAccessLog.of(meId, partnerId, AccessKind.COARSE, now.minus(Duration.ofDays(364))));

        cleanupScheduler.deleteExpiredPoints();

        assertThat(accessLogRepository.findAll()).hasSize(1);
        assertThat(accessLogRepository.findAll().get(0).getStartedAt()).isEqualTo(now.minus(Duration.ofDays(364)));
    }

    private void share(String token) throws Exception {
        put(token, "{\"enabled\":true,\"termsAgreed\":true,\"ageConfirmed\":true}").andExpect(status().isOk());
    }

    private void point(UUID userId) {
        pointRepository.save(LocationPoint.of(userId, 37.5, 127.0, null, clock.instant(), PointSource.COARSE));
    }

    private void viewPartner() throws Exception {
        mvc.perform(get("/api/v1/location/partner").header("Authorization", me)).andExpect(status().isOk());
    }

    private void viewTrack() throws Exception {
        mvc.perform(get("/api/v1/location/track").param("date", DAY.toString()).header("Authorization", me))
            .andExpect(status().isOk());
    }

    private ResultActions put(String token, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .put("/api/v1/location/sharing").header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID newUser(String nickname) {
        UUID id = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        userService.updateMe(id, new UserUpdateRequest(nickname, null));
        return id;
    }
}
