package com.ourtoday.api.comment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "comments",
    indexes = {
        @Index(name = "idx_comments_post_created", columnList = "post_id, created_at"),
        @Index(name = "idx_comments_parent", columnList = "parent_id")
    })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Comment {

    public static final int CONTENT_MAX_LENGTH = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "post_id", nullable = false)
    private UUID postId;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Column(nullable = false, length = CONTENT_MAX_LENGTH)
    private String content;

    // 답글이면 최상위 댓글 ID (한 단계만 허용), 최상위 댓글이면 null
    @Column(name = "parent_id")
    private UUID parentId;

    // 답글이 달린 댓글을 지우면 행은 남기고 삭제 표시만 한다
    @Column(nullable = false, columnDefinition = "boolean not null default false")
    private boolean deleted;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static Comment create(UUID postId, UUID authorId, String content, UUID parentId) {
        Comment comment = new Comment();
        comment.parentId = parentId;
        comment.postId = postId;
        comment.authorId = authorId;
        comment.content = content;
        return comment;
    }

    public void update(String content) {
        this.content = content;
    }

    public boolean isReply() {
        return parentId != null;
    }

    public void markDeleted() {
        this.deleted = true;
        this.content = "";
    }

    public boolean isWrittenBy(UUID userId) {
        return authorId.equals(userId);
    }
}
