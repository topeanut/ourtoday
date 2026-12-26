package com.ourtoday.api.comment.dto;

import com.ourtoday.api.comment.Comment;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CommentCreateRequest(
    @Schema(description = "댓글 내용 (공백만 불가, 최대 200자)", example = "좋았어!")
    @NotBlank @Size(max = Comment.CONTENT_MAX_LENGTH) String content,
    @Schema(description = "답글이면 부모 댓글 ID (선택). 답글에 답글을 달아도 최상위 댓글에 붙는다")
    UUID parentId
) {}
