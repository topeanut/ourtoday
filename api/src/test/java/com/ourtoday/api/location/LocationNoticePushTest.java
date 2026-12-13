package com.ourtoday.api.location;

import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.push.FakePushSender;
import com.ourtoday.api.push.MutableClock;
import com.ourtoday.api.push.PushPlatform;
import com.ourtoday.api.push.PushTokenService;
import com.ourtoday.api.location.dto.SharingRequest;
import com.ourtoday.api.user.UserService;
import com.ourtoday.api.user.dto.UserUpdateRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 제공 통보 푸시는 커밋 후에 나가므로 @Transactional 없이 서비스를 직접 호출한다. 만든 데이터는 직접 지운다 */
@SpringBootTest
@Import(MutableClock.Config.class)
class LocationNoticePushTest {

    @Autowired FakePushSender fake;
    @Autowired MutableClock clock;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired PushTokenService tokenService;
    @Autowired LocationService locationService;
    @Autowired LocationPointRepository pointRepository;
    @Autowired LocationNoticeRepository noticeRepository;
    @Autowired LocationAccessLogRepository accessLogRepository;
    @Autowired JdbcTemplate jdbc;

    private final List<UUID> userIds = new ArrayList<>();
    private UUID viewerId;
    private UUID targetId;
    private UUID coupleId;
    private String targetToken;

    @BeforeEach
    void setUp() {
        fake.reset();
        clock.reset();
        viewerId = newUser("민지");
        targetId = newUser("지호");
        coupleId = coupleService.join(targetId, coupleService.createInvite(viewerId).inviteCode()).id();
        targetToken = "tok-" + UUID.randomUUID();
        tokenService.register(targetId, targetToken, PushPlatform.ANDROID);
        locationService.setSharing(targetId, new SharingRequest(true, true, true, false));
        pointRepository.save(LocationPoint.of(targetId, 37.5, 127.0, null, clock.instant(), PointSource.COARSE));
    }

    @AfterEach
    void cleanUp() {
        for (UUID u : userIds) {
            jdbc.update("delete from location_notices where user_id = ?", u);
            jdbc.update("delete from location_access_log where viewer_id = ? or target_id = ?", u, u);
            jdbc.update("delete from location_points_enc where user_id = ?", u);
            jdbc.update("delete from location_shares where user_id = ?", u);
            jdbc.update("delete from location_share_events where user_id = ?", u);
            jdbc.update("delete from push_tokens where user_id = ?", u);
            jdbc.update("delete from couple_members where user_id = ?", u);
        }
        jdbc.update("delete from couples where id = ?", coupleId);
        for (UUID u : userIds) {
            jdbc.update("delete from user_settings where user_id = ?", u);
            jdbc.update("delete from users where id = ?", u);
        }
        userIds.clear();
    }

    @Test
    void 제공이_기록될_때마다_커밋후_푸시가_간다() {
        locationService.getPartnerLocation(viewerId);
        assertThat(fake.sent()).hasSize(1);
        assertThat(fake.sent().get(0).token()).isEqualTo(targetToken);
        assertThat(fake.sent().get(0).message().type()).isEqualTo("location_notice");
        assertThat(fake.sent().get(0).message().path()).isEqualTo("/location");

        // 10분 안 재조회는 기록·통보 없음
        clock.advance(Duration.ofMinutes(5));
        locationService.getPartnerLocation(viewerId);
        assertThat(fake.sent()).hasSize(1);

        clock.advance(Duration.ofMinutes(6));
        locationService.getPartnerLocation(viewerId);
        assertThat(fake.sent()).hasSize(2);
        assertThat(noticeRepository.findAll()).hasSize(2);
    }

    @Test
    void 푸시가_실패해도_알림함과_확인자료는_남는다() {
        fake.failWith(new IllegalStateException("fcm down"));

        locationService.getPartnerLocation(viewerId);

        assertThat(noticeRepository.findAll()).hasSize(1);
        assertThat(accessLogRepository.findAll()).hasSize(1);
    }

    private UUID newUser(String nickname) {
        UUID id = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        userService.updateMe(id, new UserUpdateRequest(nickname, null));
        userIds.add(id);
        return id;
    }
}
