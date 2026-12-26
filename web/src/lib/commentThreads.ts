import type { Comment, UUID } from "./types";

/** 최상위 댓글 하나와 그 아래 답글들. root 가 null 이면 부모가 목록에 없음(탈퇴 등) → 삭제된 댓글 자리로 표시 */
export interface CommentThread {
  root: Comment | null;
  rootId: UUID;
  replies: Comment[];
}

/**
 * 평평한 목록(오래된 순)을 최상위 + 답글 묶음으로 나눔.
 * 최상위 순서는 그대로, 부모가 목록에 없는 답글은 첫 답글 자리에 root: null 묶음으로 둠
 */
export function groupComments(list: Comment[]): CommentThread[] {
  const threads: CommentThread[] = [];
  const byId = new Map<UUID, CommentThread>();

  for (const c of list) {
    if (!c.parentId) {
      const existing = byId.get(c.id);
      if (existing) {
        existing.root = c;
        continue;
      }
      const t: CommentThread = { root: c, rootId: c.id, replies: [] };
      byId.set(c.id, t);
      threads.push(t);
      continue;
    }
    let t = byId.get(c.parentId);
    if (!t) {
      // 부모가 목록에 없음. 혹시 뒤에 나오면 위 existing 분기에서 root 가 채워짐
      t = { root: null, rootId: c.parentId, replies: [] };
      byId.set(c.parentId, t);
      threads.push(t);
    }
    t.replies.push(c);
  }
  // 답글 없이 삭제 자리만 남은 묶음은 보여줄 게 없음 (탈퇴·동시 삭제 경합)
  return threads.filter((t) => !(t.root?.deleted && t.replies.length === 0));
}

/** 화면에 보이는 댓글 수 (삭제된 댓글 자리 제외) — 피드 commentCount 와 같은 기준 */
export function visibleCount(list: Comment[]): number {
  return list.filter((c) => !c.deleted).length;
}

/** 묶음 머리가 "삭제된 댓글이에요" 자리인지 */
export function isPlaceholder(thread: CommentThread): boolean {
  return !thread.root || thread.root.deleted;
}
