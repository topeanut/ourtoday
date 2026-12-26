package com.ourtoday.api.push;

import com.ourtoday.api.calendar.CalendarMemoService;
import com.ourtoday.api.calendar.dto.CalendarMemoCreateRequest;
import com.ourtoday.api.comment.CommentService;
import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.post.PostRepository;
import com.ourtoday.api.post.PostService;
import com.ourtoday.api.post.dto.PostCreateRequest;
import com.ourtoday.api.post.dto.PostResponse;
import com.ourtoday.api.push.event.PostCreatedEvent;
import com.ourtoday.api.reaction.EmojiType;
import com.ourtoday.api.reaction.ReactionService;
import com.ourtoday.api.user.User;
import com.ourtoday.api.user.UserService;
import com.ourtoday.api.user.dto.UserSettingsUpdateRequest;
import com.ourtoday.api.user.dto.UserUpdateRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 이벤트는 커밋 후에 처리되므로 @Transactional 없이 서비스를 직접 호출한다. 만든 데이터는 직접 지운다 */
@SpringBootTest
@Import(MutableClock.Config.class)
class PushNotifierTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @Autowired FakePushSender fake;
    @Autowired MutableClock clock;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired PostService postService;
    @Autowired ReactionService reactionService;
    @Autowired CommentService commentService;
    @Autowired CalendarMemoService memoService;
    @Autowired PushTokenService tokenService;
    @Autowired PostRepository postRepository;
    @Autowired ApplicationEventPublisher publisher;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    private final List<UUID> userIds = new ArrayList<>();
    private UUID a;
    private UUID b;
    private UUID coupleId;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void setUp() {
        fake.reset();
        clock.reset();
        a = newUser("민지");
        b = newUser("지호");
        String code = coupleService.createInvite(a).inviteCode();
        coupleId = coupleService.join(b, code).id();
        tokenA = addToken(a);
        tokenB = addToken(b);
    }

    @AfterEach
    void cleanUp() {
        for (UUID u : userIds) {
            jdbc.update("delete from reactions where user_id = ?", u);
        }
        jdbc.update("delete from reactions where post_id in (select id from posts where couple_id = ?)", coupleId);
        jdbc.update("delete from comments where post_id in (select id from posts where couple_id = ?)", coupleId);
        jdbc.update("delete from calendar_memos where couple_id = ?", coupleId);
        jdbc.update("delete from post_images where post_id in (select id from posts where couple_id = ?)", coupleId);
        jdbc.update("delete from posts where couple_id = ?", coupleId);
        for (UUID u : userIds) {
            jdbc.update("delete from push_tokens where user_id = ?", u);
            jdbc.update("delete from couple_members where user_id = ?", u);
        }
        jdbc.update("delete from couples where id = ?", coupleId);
        jdbc.update("delete from couples where id not in (select couple_id from couple_members)");
        for (UUID u : userIds) {
            jdbc.update("delete from user_settings where user_id = ?", u);
            jdbc.update("delete from users where id = ?", u);
        }
        userIds.clear();
    }

    private UUID newUser(String nickname) {
        User user = userService.findOrCreateByKakaoId("kakao-" + nickname + "-" + UUID.randomUUID());
        userService.updateMe(user.getId(), new UserUpdateRequest(nickname, null));
        userIds.add(user.getId());
        return user.getId();
    }

    private String addToken(UUID userId) {
        String token = "tok-" + UUID.randomUUID();
        tokenService.register(userId, token, PushPlatform.ANDROID);
        return token;
    }

    private PostResponse post(UUID author, LocalDate date) {
        return postService.create(author, new PostCreateRequest("비밀 일기 내용", date, List.of(), null));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(KST));
    }

    private List<FakePushSender.Sent> sentTo(String token) {
        return fake.sent().stream().filter(s -> s.token().equals(token)).toList();
    }

    @Test
    void 상대가_오늘_기록하면_나에게_간다() {
        PostResponse p = post(b, today());

        assertThat(sentTo(tokenA)).hasSize(1);
        PushMessage m = sentTo(tokenA).get(0).message();
        assertThat(m.body()).isEqualTo("지호가 오늘의 기록을 남겼어요");
        assertThat(m.path()).isEqualTo("/posts/" + p.id());
        assertThat(m.type()).isEqualTo("partner_post");
        assertThat(m.body()).doesNotContain("비밀 일기 내용");
        assertThat(sentTo(tokenB)).isEmpty();
    }

    @Test
    void 지난_날짜_기록은_날짜를_넣는다() {
        LocalDate past = today().minusDays(2);

        post(b, past);

        assertThat(sentTo(tokenA)).extracting(s -> s.message().body())
            .containsExactly("지호가 " + past.getMonthValue() + "월 " + past.getDayOfMonth() + "일의 기록을 남겼어요");
    }

    @Test
    void 상대_기록_알림을_끄면_안_간다() {
        userService.updateSettings(a, new UserSettingsUpdateRequest(null, false, null, null, null));

        post(b, today());

        assertThat(fake.sent()).isEmpty();
    }

    @Test
    void 반응하면_작성자에게_가고_10분_안_중복은_한_번() {
        PostResponse p = post(a, today());
        fake.reset();

        reactionService.toggle(b, p.id(), EmojiType.HEART);
        reactionService.toggle(b, p.id(), EmojiType.HEART);
        reactionService.toggle(b, p.id(), EmojiType.LAUGH);

        assertThat(fake.sent()).hasSize(1);
        FakePushSender.Sent sent = fake.sent().get(0);
        assertThat(sent.token()).isEqualTo(tokenA);
        assertThat(sent.message().body()).isEqualTo("지호가 내 기록에 반응했어요");
        assertThat(sent.message().path()).isEqualTo("/posts/" + p.id());
        assertThat(sent.message().type()).isEqualTo("reaction");

        clock.advance(Duration.ofMinutes(11));
        reactionService.toggle(b, p.id(), EmojiType.HEART);

        assertThat(fake.sent()).hasSize(2);
    }

    @Test
    void 내_글에_내가_반응하면_안_간다() {
        PostResponse p = post(a, today());
        fake.reset();

        reactionService.toggle(a, p.id(), EmojiType.HEART);

        assertThat(fake.sent()).isEmpty();
    }

    @Test
    void 반응_알림을_끄면_안_간다() {
        PostResponse p = post(a, today());
        fake.reset();
        userService.updateSettings(a, new UserSettingsUpdateRequest(null, null, false, null, null));

        reactionService.toggle(b, p.id(), EmojiType.HEART);

        assertThat(fake.sent()).isEmpty();
    }

    @Test
    void 커플이_해제되면_안_간다() {
        coupleService.breakUp(a);

        tx.executeWithoutResult(s ->
            publisher.publishEvent(new PostCreatedEvent(UUID.randomUUID(), b, coupleId, today())));

        assertThat(fake.sent()).isEmpty();
    }

    @Test
    void 합류하면_초대한_사람에게만_간다() {
        coupleService.breakUp(a);
        fake.reset();
        UUID c = newUser("하늘");
        String code = coupleService.createInvite(a).inviteCode();
        addToken(c);

        coupleService.join(c, code);

        assertThat(fake.sent()).hasSize(1);
        FakePushSender.Sent sent = fake.sent().get(0);
        assertThat(sent.token()).isEqualTo(tokenA);
        assertThat(sent.message().body()).isEqualTo("하늘님과 연결됐어요. 첫 기록을 남겨 보세요");
        assertThat(sent.message().path()).isEqualTo("/");
        assertThat(sent.message().type()).isEqualTo("couple_connected");
    }

    @Test
    void 알림이_실패해도_기록_저장은_성공한다() {
        fake.failWith(new IllegalStateException("fcm down"));

        PostResponse p = post(b, today());

        assertThat(postRepository.findById(p.id())).isPresent();
    }

    @Test
    void 상대가_내_기록에_댓글을_달면_나에게_간다() {
        PostResponse p = post(a, today());
        fake.reset();

        commentService.create(b, p.id(), "비밀 댓글 내용");

        assertThat(fake.sent()).hasSize(1);
        FakePushSender.Sent sent = fake.sent().get(0);
        assertThat(sent.token()).isEqualTo(tokenA);
        assertThat(sent.message().body()).isEqualTo("지호가 내 기록에 댓글을 남겼어요");
        assertThat(sent.message().body()).doesNotContain("비밀 댓글 내용");
        assertThat(sent.message().path()).isEqualTo("/posts/" + p.id());
        assertThat(sent.message().type()).isEqualTo("comment");
    }

    @Test
    void 내가_댓글_단_상대_기록에_상대가_댓글을_달면_나에게_간다() {
        PostResponse p = post(b, today());
        commentService.create(a, p.id(), "좋다");
        fake.reset();

        commentService.create(b, p.id(), "고마워");

        assertThat(sentTo(tokenA)).extracting(s -> s.message().body())
            .containsExactly("지호가 댓글에 답했어요");
        assertThat(sentTo(tokenB)).isEmpty();
    }

    @Test
    void 내가_댓글_안_단_상대_기록에_상대가_댓글을_달면_안_간다() {
        PostResponse p = post(b, today());
        fake.reset();

        commentService.create(b, p.id(), "혼잣말");

        assertThat(fake.sent()).isEmpty();
    }

    @Test
    void 내_댓글에_상대가_답글을_달면_답글_문구() {
        PostResponse p = post(b, today());
        UUID c = commentService.create(a, p.id(), "원댓글").id();
        fake.reset();

        commentService.create(b, p.id(), "답글", c);

        assertThat(sentTo(tokenA)).extracting(s -> s.message().body())
            .containsExactly("지호가 내 댓글에 답글을 남겼어요");
    }

    @Test
    void 내_기록이고_내_댓글_묶음이면_답글_문구가_우선() {
        PostResponse p = post(a, today());
        UUID c = commentService.create(a, p.id(), "원댓글").id();
        fake.reset();

        commentService.create(b, p.id(), "답글", c);

        assertThat(sentTo(tokenA)).extracting(s -> s.message().body())
            .containsExactly("지호가 내 댓글에 답글을 남겼어요");
    }

    @Test
    void 내_답글이_있는_묶음에_답하면_답글_문구() {
        PostResponse p = post(a, today());
        UUID c = commentService.create(b, p.id(), "원댓글").id();
        commentService.create(a, p.id(), "내 답글", c);
        clock.advance(Duration.ofMinutes(4));
        fake.reset();

        commentService.create(b, p.id(), "또 답글", c);

        assertThat(sentTo(tokenA)).extracting(s -> s.message().body())
            .containsExactly("지호가 내 댓글에 답글을 남겼어요");
    }

    @Test
    void 내_기록의_상대_묶음에_상대가_답하면_기록_문구() {
        PostResponse p = post(a, today());
        UUID c = commentService.create(b, p.id(), "원댓글").id();
        clock.advance(Duration.ofMinutes(4));
        fake.reset();

        commentService.create(b, p.id(), "혼자 답글", c);

        assertThat(sentTo(tokenA)).extracting(s -> s.message().body())
            .containsExactly("지호가 내 기록에 댓글을 남겼어요");
    }

    @Test
    void 다른_묶음에만_내_댓글이_있으면_기존_답했어요_문구() {
        PostResponse p = post(b, today());
        commentService.create(a, p.id(), "다른 묶음");
        UUID c = commentService.create(b, p.id(), "원댓글").id();
        clock.advance(Duration.ofMinutes(4));
        fake.reset();

        commentService.create(b, p.id(), "혼자 답글", c);

        assertThat(sentTo(tokenA)).extracting(s -> s.message().body())
            .containsExactly("지호가 댓글에 답했어요");
    }

    @Test
    void 댓글은_같은_기록에서_3분_안에는_한_번만_간다() {
        PostResponse p = post(a, today());
        fake.reset();

        commentService.create(b, p.id(), "하나");
        commentService.create(b, p.id(), "둘");
        assertThat(fake.sent()).hasSize(1);

        clock.advance(Duration.ofMinutes(4));
        commentService.create(b, p.id(), "셋");
        assertThat(fake.sent()).hasSize(2);
    }

    @Test
    void 댓글_알림을_끄면_안_간다() {
        PostResponse p = post(a, today());
        fake.reset();
        userService.updateSettings(a, new UserSettingsUpdateRequest(null, null, null, false, null));

        commentService.create(b, p.id(), "댓글");

        assertThat(fake.sent()).isEmpty();
    }

    @Test
    void 상대가_캘린더_메모를_남기면_나에게_간다() {
        LocalDate day = today().plusDays(5);

        memoService.create(b, new CalendarMemoCreateRequest(day, "비밀 일정", null, null, null));

        assertThat(fake.sent()).hasSize(1);
        FakePushSender.Sent sent = fake.sent().get(0);
        assertThat(sent.token()).isEqualTo(tokenA);
        assertThat(sent.message().body())
            .isEqualTo("지호가 " + day.getMonthValue() + "월 " + day.getDayOfMonth() + "일에 메모를 남겼어요");
        assertThat(sent.message().body()).doesNotContain("비밀 일정");
        assertThat(sent.message().path()).isEqualTo("/calendar?date=" + day);
        assertThat(sent.message().type()).isEqualTo("calendar_memo");
    }

    @Test
    void 캘린더_메모_알림을_끄면_안_간다() {
        userService.updateSettings(a, new UserSettingsUpdateRequest(null, null, null, null, false));

        memoService.create(b, new CalendarMemoCreateRequest(today(), "일정", null, null, null));

        assertThat(fake.sent()).isEmpty();
    }
}
