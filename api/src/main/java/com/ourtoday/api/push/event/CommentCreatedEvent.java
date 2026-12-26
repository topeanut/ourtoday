package com.ourtoday.api.push.event;

import java.util.UUID;

public record CommentCreatedEvent(UUID postId, UUID commenterId, UUID parentId) {
}
