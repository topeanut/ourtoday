package com.ourtoday.api.push;

import com.ourtoday.api.comment.CommentRepository;
import com.ourtoday.api.couple.Couple;
import com.ourtoday.api.couple.CoupleMember;
import com.ourtoday.api.couple.CoupleMemberRepository;
import com.ourtoday.api.couple.CoupleRepository;
import com.ourtoday.api.post.Post;
import com.ourtoday.api.post.PostRepository;
import com.ourtoday.api.push.event.CalendarMemoCreatedEvent;
import com.ourtoday.api.push.event.CommentCreatedEvent;
import com.ourtoday.api.push.event.CoupleConnectedEvent;
import com.ourtoday.api.push.event.PostCreatedEvent;
import com.ourtoday.api.push.event.ReactionAddedEvent;
import com.ourtoday.api.user.UserRepository;
import com.ourtoday.api.user.UserSettings;
import com.ourtoday.api.user.UserSettingsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 도메인 이벤트(커밋 후)를 푸시 알림으로 바꾼다. 알림 제목은 고정이고 본문에 기록 내용은 넣지 않는다.
 * 어떤 실패도 원 요청(기록·반응·연결)에 영향을 주지 않도록 리스너 안에서 모두 삼킨다
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PushNotifier {

    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Seoul");
    private static final Duration REACTION_DEDUPE = Duration.ofMinutes(10);
    /** 댓글을 몇 개 이어서 달면 첫 번째만 알린다 (대화처럼 주고받을 때 알림 폭주 방지) */
    private static final Duration COMMENT_DEDUPE = Duration.ofMinutes(3);
    private static final int DEDUPE_CLEANUP_THRESHOLD = 1000;

    private final PushDispatcher dispatcher;
    private final CoupleRepository coupleRepository;
    private final CoupleMemberRepository coupleMemberRepository;
    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final UserRepository userRepository;
    private final UserSettingsRepository settingsRepository;
    private final Clock clock;

    /** "종류:보낸사람:기록" → 마지막으로 알린 시각 */
    private final ConcurrentHashMap<String, Instant> recentSends = new ConcurrentHashMap<>();

    @Async(PushConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPostCreated(PostCreatedEvent event) {
        safely("partner_post", () -> {
            if (!isConnected(event.coupleId())) {
                return;
            }
            Optional<UUID> partner = otherMemberIds(event.coupleId(), event.authorId()).stream().findFirst();
            if (partner.isEmpty() || !allows(partner.get(), UserSettings::isNotifyPartnerPost)) {
                return;
            }
            String name = nicknameOf(event.authorId());
            LocalDate today = LocalDate.now(clock.withZone(SERVICE_ZONE));
            LocalDate posted = event.postedDate();
            String what = posted.equals(today)
                ? "오늘의 기록"
                : posted.getMonthValue() + "월 " + posted.getDayOfMonth() + "일의 기록";
            dispatcher.sendToUsers(List.of(partner.get()), new PushMessage(
                name + Josa.iGa(name) + " " + what + "을 남겼어요",
                "/posts/" + event.postId(), "partner_post"));
        });
    }

    @Async(PushConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReactionAdded(ReactionAddedEvent event) {
        safely("reaction", () -> {
            Post post = postRepository.findById(event.postId()).orElse(null);
            if (post == null || post.getAuthorId().equals(event.reactorId())
                || !isConnected(post.getCoupleId())
                || !allows(post.getAuthorId(), UserSettings::isNotifyReaction)
                || isRecentDuplicate("reaction:" + event.reactorId() + ":" + event.postId(), REACTION_DEDUPE)) {
                return;
            }
            String name = nicknameOf(event.reactorId());
            dispatcher.sendToUsers(List.of(post.getAuthorId()), new PushMessage(
                name + Josa.iGa(name) + " 내 기록에 반응했어요", "/posts/" + event.postId(), "reaction"));
        });
    }

    /**
     * 상대가 댓글을 달면, 내 기록이거나 내가 댓글을 단 기록일 때만 알린다
     * (상대가 자기 기록에 혼자 남긴 댓글까지 알리면 소음이 됨)
     */
    @Async(PushConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommentCreated(CommentCreatedEvent event) {
        safely("comment", () -> {
            Post post = postRepository.findById(event.postId()).orElse(null);
            if (post == null || !isConnected(post.getCoupleId())) {
                return;
            }
            Optional<UUID> partner = otherMemberIds(post.getCoupleId(), event.commenterId()).stream().findFirst();
            if (partner.isEmpty()) {
                return;
            }
            boolean partnersPost = post.getAuthorId().equals(partner.get());
            if (!partnersPost && !commentRepository.existsByPostIdAndAuthorId(post.getId(), partner.get())) {
                return;
            }
            if (!allows(partner.get(), UserSettings::isNotifyComment)
                || isRecentDuplicate("comment:" + event.commenterId() + ":" + post.getId(), COMMENT_DEDUPE)) {
                return;
            }
            String name = nicknameOf(event.commenterId());
            // 우선순위: 내 댓글 묶음에 달린 답글 > 내 기록의 댓글 > 기존 "댓글에 답했어요"
            boolean inThread = isInMyThread(event.parentId(), partner.get());
            String body = inThread
                ? name + Josa.iGa(name) + " 내 댓글에 답글을 남겼어요"
                : partnersPost
                    ? name + Josa.iGa(name) + " 내 기록에 댓글을 남겼어요"
                    : name + Josa.iGa(name) + " 댓글에 답했어요";
            dispatcher.sendToUsers(List.of(partner.get()), new PushMessage(body, "/posts/" + post.getId(), "comment"));
        });
    }

    /** 답글이 달린 최상위 댓글(묶음)이 내 것이거나, 그 묶음에 내 답글이 있으면 true (삭제된 부모도 작성자로 판단) */
    private boolean isInMyThread(UUID parentId, UUID userId) {
        if (parentId == null) {
            return false;
        }
        boolean myParent = commentRepository.findById(parentId)
            .map(parent -> parent.getAuthorId().equals(userId))
            .orElse(false);
        return myParent || commentRepository.existsByParentIdAndAuthorId(parentId, userId);
    }

    @Async(PushConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCalendarMemoCreated(CalendarMemoCreatedEvent event) {
        safely("calendar_memo", () -> {
            if (!isConnected(event.coupleId())) {
                return;
            }
            Optional<UUID> partner = otherMemberIds(event.coupleId(), event.authorId()).stream().findFirst();
            if (partner.isEmpty() || !allows(partner.get(), UserSettings::isNotifyCalendarMemo)) {
                return;
            }
            String name = nicknameOf(event.authorId());
            LocalDate date = event.date();
            dispatcher.sendToUsers(List.of(partner.get()), new PushMessage(
                name + Josa.iGa(name) + " " + date.getMonthValue() + "월 " + date.getDayOfMonth() + "일에 메모를 남겼어요",
                "/calendar?date=" + date, "calendar_memo"));
        });
    }

    @Async(PushConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCoupleConnected(CoupleConnectedEvent event) {
        safely("couple_connected", () -> {
            if (!isConnected(event.coupleId())) {
                return;
            }
            Optional<UUID> inviter = otherMemberIds(event.coupleId(), event.joinerId()).stream().findFirst();
            if (inviter.isEmpty()) {
                return;
            }
            dispatcher.sendToUsers(List.of(inviter.get()), new PushMessage(
                nicknameOf(event.joinerId()) + "님과 연결됐어요. 첫 기록을 남겨 보세요", "/", "couple_connected"));
        });
    }

    private boolean isConnected(UUID coupleId) {
        return coupleRepository.findById(coupleId).filter(Couple::isConnected).isPresent();
    }

    private List<UUID> otherMemberIds(UUID coupleId, UUID userId) {
        return coupleMemberRepository.findByCoupleIdOrderByJoinedAtAsc(coupleId).stream()
            .map(CoupleMember::getUserId)
            .filter(id -> !id.equals(userId))
            .toList();
    }

    /** 설정 행이 없으면 기본값(켜짐) */
    private boolean allows(UUID userId, Predicate<UserSettings> flag) {
        return settingsRepository.findById(userId).map(flag::test).orElse(true);
    }

    private String nicknameOf(UUID userId) {
        return userRepository.findById(userId).orElseThrow().getNickname();
    }

    /** 같은 key 는 window 안에 한 번만 알린다. true 면 이미 알렸음 */
    private boolean isRecentDuplicate(String key, Duration window) {
        Instant now = clock.instant();
        if (recentSends.size() > DEDUPE_CLEANUP_THRESHOLD) {
            // 가장 긴 간격 기준으로 정리 (짧은 간격 항목은 조금 늦게 지워져도 판정에는 영향 없음)
            recentSends.values().removeIf(at -> at.plus(REACTION_DEDUPE).isBefore(now));
        }
        boolean[] duplicate = {false};
        recentSends.compute(key, (k, last) -> {
            if (last != null && now.isBefore(last.plus(window))) {
                duplicate[0] = true;
                return last;
            }
            return now;
        });
        return duplicate[0];
    }

    private void safely(String type, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("푸시 알림 준비 실패 type={}", type, e);
        }
    }
}
