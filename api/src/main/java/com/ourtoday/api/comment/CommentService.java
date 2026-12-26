package com.ourtoday.api.comment;

import com.ourtoday.api.comment.dto.CommentResponse;
import com.ourtoday.api.common.error.BusinessException;
import com.ourtoday.api.common.error.ErrorCode;
import com.ourtoday.api.post.PostService;
import com.ourtoday.api.push.event.CommentCreatedEvent;
import com.ourtoday.api.user.ProfileImageResolver;
import com.ourtoday.api.user.User;
import com.ourtoday.api.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CommentService {

    private final CommentRepository commentRepository;
    private final PostService postService;
    private final UserRepository userRepository;
    private final ProfileImageResolver profileImages;
    private final ApplicationEventPublisher publisher;

    @Transactional(readOnly = true)
    public List<CommentResponse> list(UUID userId, UUID postId) {
        postService.getPostInMyCouple(userId, postId);
        List<Comment> comments = commentRepository.findByPostIdOrderByCreatedAtAsc(postId);
        Map<UUID, User> users = loadUsers(comments);
        return comments.stream().map(c -> toResponse(c, users)).toList();
    }

    // 내부 호출은 프록시를 거치지 않으므로 여기에도 트랜잭션이 필요하다 (AFTER_COMMIT 알림 때문)
    @Transactional
    public CommentResponse create(UUID userId, UUID postId, String content) {
        return create(userId, postId, content, null);
    }

    @Transactional
    public CommentResponse create(UUID userId, UUID postId, String content, UUID parentId) {
        postService.getPostInMyCouple(userId, postId);
        UUID rootId = parentId == null ? null : resolveRootId(postId, parentId);
        Comment comment = commentRepository.save(Comment.create(postId, userId, content, rootId));
        publisher.publishEvent(new CommentCreatedEvent(postId, userId, comment.getParentId()));
        return toResponse(comment, loadUsers(List.of(comment)));
    }

    // 같은 기록의 댓글만 부모가 될 수 있고, 답글에 답글을 달면 최상위 댓글에 붙인다
    private UUID resolveRootId(UUID postId, UUID parentId) {
        Comment parent = commentRepository.findById(parentId)
            .filter(c -> c.getPostId().equals(postId))
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "댓글을 찾을 수 없습니다."));
        return parent.isReply() ? parent.getParentId() : parent.getId();
    }

    @Transactional
    public CommentResponse update(UUID userId, UUID postId, UUID commentId, String content) {
        Comment comment = findOwned(userId, postId, commentId);
        if (comment.isDeleted()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "댓글을 찾을 수 없습니다.");
        }
        comment.update(content);
        commentRepository.flush();
        return toResponse(comment, loadUsers(List.of(comment)));
    }

    @Transactional
    public void delete(UUID userId, UUID postId, UUID commentId) {
        Comment comment = findOwned(userId, postId, commentId);
        if (comment.isReply()) {
            deleteReply(comment);
        } else if (commentRepository.existsByParentId(comment.getId())) {
            // 답글이 달린 최상위 댓글은 자리만 남긴다 (이미 삭제 자리여도 그대로 둔다)
            comment.markDeleted();
        } else {
            commentRepository.delete(comment);
        }
    }

    // 답글을 지운 뒤 삭제 자리만 남은 부모에 더는 답글이 없으면 부모도 함께 지운다
    private void deleteReply(Comment reply) {
        UUID parentId = reply.getParentId();
        commentRepository.delete(reply);
        commentRepository.flush();
        commentRepository.findById(parentId)
            .filter(Comment::isDeleted)
            .filter(parent -> !commentRepository.existsByParentId(parentId))
            .ifPresent(commentRepository::delete);
    }

    private Comment findOwned(UUID userId, UUID postId, UUID commentId) {
        postService.getPostInMyCouple(userId, postId);
        Comment comment = commentRepository.findById(commentId)
            .filter(c -> c.getPostId().equals(postId))
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "댓글을 찾을 수 없습니다."));
        if (!comment.isWrittenBy(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "작성자만 수정/삭제할 수 있습니다.");
        }
        return comment;
    }

    private Map<UUID, User> loadUsers(List<Comment> comments) {
        List<UUID> ids = comments.stream().map(Comment::getAuthorId).distinct().toList();
        return userRepository.findAllById(ids).stream()
            .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private CommentResponse toResponse(Comment comment, Map<UUID, User> users) {
        User author = users.get(comment.getAuthorId());
        return CommentResponse.of(comment, author, profileImages.urlOf(author));
    }
}
