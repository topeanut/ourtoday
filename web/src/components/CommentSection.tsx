"use client";

import { useEffect, useRef, useState } from "react";
import useSWR from "swr";
import { api, ApiError, errorMessage, fetcher, revalidateAll } from "@/lib/api";
import { relativeTime } from "@/lib/date";
import { canRequestReview, REVIEW_DELAY_MS, requestReview } from "@/lib/review";
import { useKeyboardViewport } from "@/lib/useKeyboardViewport";
import { groupComments, isPlaceholder, visibleCount, type CommentThread } from "@/lib/commentThreads";
import type { Comment, UUID } from "@/lib/types";
import { EditIcon, MoreIcon, TrashIcon } from "./Icons";
import { useSession } from "./Session";
import { useToast } from "./Toast";
import { CommentsSkeleton } from "./Skeletons";
import { Avatar, Button, Confirm, IconButton, inputClass, MenuItem, Pressable, Sheet } from "./ui";

const MAX = 200;
/** 서버 저장 전 임시 댓글 id 앞에 붙음 */
const PENDING_PREFIX = "pending:";
const COUNT_FROM = 180;

/**
 * 답글 대상. rootId 는 항상 묶음 머리(pending 을 그 묶음 끝에 두기 위해),
 * parentId 는 서버에 보낼 부모 — 보통 rootId 와 같고, 머리가 목록에 없는 묶음이면 그 묶음의 답글(서버가 같은 부모로 맞춤)
 */
interface ReplyTarget {
  rootId: UUID;
  parentId: UUID;
  /** null 이면 삭제된 댓글 자리에 다는 답글 */
  nickname: string | null;
}

export function CommentSection({ postId, postAuthorId }: { postId: string; postAuthorId: string }) {
  const { me } = useSession();
  const toast = useToast();
  const { data, error, mutate } = useSWR<Comment[]>(`/posts/${postId}/comments`, fetcher);
  const [menuFor, setMenuFor] = useState<Comment | null>(null);
  const [editing, setEditing] = useState<Comment | null>(null);
  const [deleting, setDeleting] = useState<Comment | null>(null);
  const [busy, setBusy] = useState(false);
  const [replyTo, setReplyTo] = useState<ReplyTarget | null>(null);
  const reviewDone = useRef(false);

  // 내 글에 상대 댓글이 보이면(= 기분 좋은 순간) 스토어 리뷰 요청. 마운트당 1회
  useEffect(() => {
    if (reviewDone.current || postAuthorId !== me.id) return;
    const seen = data?.some((c) => c.author.id !== me.id && !c.deleted && !c.id.startsWith(PENDING_PREFIX));
    if (!seen || !canRequestReview()) return;
    const t = setTimeout(() => {
      if (reviewDone.current) return;
      reviewDone.current = true;
      requestReview();
    }, REVIEW_DELAY_MS);
    return () => clearTimeout(t);
  }, [data, postAuthorId, me.id]);

  // 목록·상세 게시글(댓글 수)·피드 미리보기를 한꺼번에 다시 불러옴
  const refresh = async () => {
    await mutate();
    revalidateAll();
  };

  /** 서버 응답을 기다리지 않고 바로 목록에 붙임. 실패하면 SWR 이 원래 목록으로 되돌림 */
  const create = async (content: string) => {
    const target = replyTo;
    // 답글 부모는 보내는 시점의 목록에서 다시 찾음 (그 사이 지워졌을 수 있음)
    let parentId: UUID | undefined;
    if (target) {
      const t = groupComments(data ?? []).find((g) => g.rootId === target.rootId);
      const first = t?.replies.find((c) => !c.id.startsWith(PENDING_PREFIX));
      parentId = t ? (t.root ? t.root.id : first?.id) : undefined;
      if (!parentId) {
        setReplyTo(null);
        throw new Error("답글을 달 댓글이 없어졌어요");
      }
    }
    const now = new Date().toISOString();
    const author = { id: me.id, nickname: me.nickname, profileImageUrl: me.profileImageUrl };
    const temp: Comment = {
      id: `${PENDING_PREFIX}${now}`,
      parentId: target?.rootId ?? null,
      deleted: false,
      author,
      content,
      createdAt: now,
      updatedAt: now,
    };
    const body = parentId ? { content, parentId } : { content };
    try {
      await mutate(
        async (cur) => {
          const saved = await api<Comment>(`/posts/${postId}/comments`, { method: "POST", body });
          return [...(cur ?? []), saved];
        },
        { optimisticData: (cur) => [...(cur ?? []), temp], rollbackOnError: true, revalidate: false },
      );
    } catch (e) {
      // 답글 대상이 이미 없으면 다음 전송도 같은 404 가 나므로 대상을 비움
      if (target && e instanceof ApiError && e.status === 404) setReplyTo((cur) => (cur === target ? null : cur));
      throw e;
    }
    // 그 사이 다른 대상을 골랐으면 그대로 둠
    setReplyTo((cur) => (cur === target ? null : cur));
    revalidateAll();
  };

  const startReply = (thread: CommentThread, nickname: string | null) => {
    const parentId = thread.root?.id ?? thread.replies[0].id;
    setReplyTo({ rootId: thread.rootId, parentId, nickname });
  };

  /** 시트를 바로 닫고 목록에 먼저 반영, 실패하면 되돌리고 토스트 */
  const saveEdit = async (content: string) => {
    if (!editing) return;
    const target = editing;
    setEditing(null);
    try {
      await mutate(
        async (cur) => {
          const saved = await api<Comment>(`/posts/${postId}/comments/${target.id}`, { method: "PATCH", body: { content } });
          return (cur ?? []).map((c) => (c.id === saved.id ? saved : c));
        },
        {
          optimisticData: (cur) => (cur ?? []).map((c) => (c.id === target.id ? { ...c, content } : c)),
          rollbackOnError: true,
          revalidate: false,
        },
      );
      revalidateAll();
    } catch (e) {
      toast(errorMessage(e));
    }
  };

  const remove = async () => {
    if (!deleting) return;
    setBusy(true);
    try {
      await api(`/posts/${postId}/comments/${deleting.id}`, { method: "DELETE" });
      setDeleting(null);
      setReplyTo((cur) => (cur && (cur.parentId === deleting.id || cur.rootId === deleting.id) ? null : cur));
      toast(deleting.parentId ? "답글을 지웠어요" : "댓글을 지웠어요");
      await refresh();
    } catch (e) {
      toast(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  const threads = data ? groupComments(data) : [];
  const count = data ? visibleCount(data) : 0;
  // 답글 달린 최상위를 지우면 자리만 남음 → 확인창에 안내
  const deletingHasReplies = !!deleting && !deleting.parentId && !!data?.some((c) => c.parentId === deleting.id);

  return (
    <section className="mt-6" aria-label="댓글">
      <h2 className="mb-1 px-1 text-sm font-semibold">
        댓글 {count > 0 && <span className="text-brand-strong">{count}</span>}
      </h2>

      {error && !data ? (
        <p className="py-8 text-center text-sm text-sub">댓글을 불러오지 못했어요</p>
      ) : !data ? (
        <CommentsSkeleton />
      ) : threads.length === 0 ? (
        <p className="py-8 text-center text-sm text-sub">아직 댓글이 없어요</p>
      ) : (
        <ul className="divide-y divide-line">
          {threads.map((t) => (
            <li key={t.rootId} className="py-3.5">
              {isPlaceholder(t) ? (
                <PlaceholderRow onReply={() => startReply(t, null)} />
              ) : (
                <CommentRow
                  c={t.root!}
                  mine={t.root!.author.id === me.id}
                  onReply={() => startReply(t, t.root!.author.nickname)}
                  onMenu={() => setMenuFor(t.root)}
                />
              )}
              {t.replies.length > 0 && (
                <ul className="mt-3 space-y-3 pl-11" aria-label="답글">
                  {t.replies.map((r) => (
                    <li key={r.id}>
                      <CommentRow
                        c={r}
                        reply
                        mine={r.author.id === me.id}
                        onReply={() => startReply(t, r.author.nickname)}
                        onMenu={() => setMenuFor(r)}
                      />
                    </li>
                  ))}
                </ul>
              )}
            </li>
          ))}
        </ul>
      )}

      {/* 모바일은 화면 하단 고정 입력창이 마지막 댓글을 가리지 않게 여백 */}
      <div className="h-28 md:h-4" aria-hidden />
      <Composer
        replyLabel={replyTo ? (replyTo.nickname ? `${replyTo.nickname}에게 답글` : "삭제된 댓글에 답글") : null}
        replyKey={replyTo}
        onCancelReply={() => setReplyTo(null)}
        onSubmit={create}
        onEngage={() => {
          reviewDone.current = true;
        }}
      />

      <Sheet open={!!menuFor} onClose={() => setMenuFor(null)}>
        <div className="flex flex-col">
          <MenuItem
            icon={<EditIcon className="h-5 w-5" />}
            onClick={() => {
              setEditing(menuFor);
              setMenuFor(null);
            }}
          >
            수정하기
          </MenuItem>
          <MenuItem
            danger
            icon={<TrashIcon className="h-5 w-5" />}
            onClick={() => {
              setDeleting(menuFor);
              setMenuFor(null);
            }}
          >
            삭제하기
          </MenuItem>
        </div>
      </Sheet>

      <Sheet open={!!editing} onClose={() => setEditing(null)} title={editing?.parentId ? "답글 수정" : "댓글 수정"}>
        {editing && <EditForm key={editing.id} initial={editing.content} onSubmit={saveEdit} />}
      </Sheet>

      <Confirm
        open={!!deleting}
        title={deleting?.parentId ? "이 답글을 지울까요?" : "이 댓글을 지울까요?"}
        desc={
          deletingHasReplies ? (
            <>
              지운 댓글은 되돌릴 수 없어요.
              <br />
              답글은 그대로 남아요.
            </>
          ) : (
            "지운 댓글은 되돌릴 수 없어요."
          )
        }
        confirmText="삭제"
        danger
        loading={busy}
        onConfirm={remove}
        onClose={() => setDeleting(null)}
      />
    </section>
  );
}

/** 댓글·답글 한 줄. 답글은 작은 아바타 */
function CommentRow({
  c,
  reply,
  mine,
  onReply,
  onMenu,
}: {
  c: Comment;
  reply?: boolean;
  mine: boolean;
  onReply: () => void;
  onMenu: () => void;
}) {
  const pending = c.id.startsWith(PENDING_PREFIX);
  return (
    <div className={`flex px-1 ${reply ? "gap-2.5" : "gap-3"} ${pending ? "animate-fade opacity-60" : ""}`} aria-busy={pending || undefined}>
      <Avatar name={c.author.nickname} seed={c.author.id} src={c.author.profileImageUrl} size={reply ? 24 : 32} />
      <div className="min-w-0 flex-1">
        <p className="flex items-baseline gap-2">
          <span className="text-sm font-semibold">{c.author.nickname}</span>
          <span className="text-xs text-sub">{relativeTime(c.createdAt)}</span>
          {!pending && <ReplyButton onClick={onReply} label={`${c.author.nickname}에게 답글`} />}
        </p>
        <p className="mt-0.5 whitespace-pre-line break-words text-[15px] leading-relaxed">{c.content}</p>
      </div>
      {mine && !pending && (
        <IconButton onClick={onMenu} tone="sub" label={reply ? "답글 더보기" : "댓글 더보기"} className="-mr-2.5 -mt-2">
          <MoreIcon className="h-5 w-5" />
        </IconButton>
      )}
    </div>
  );
}

/** 답글이 남아 있는 삭제 댓글(또는 목록에 없는 부모) 자리 */
function PlaceholderRow({ onReply }: { onReply: () => void }) {
  return (
    <p className="flex items-baseline gap-2 px-1">
      <span className="text-sm text-sub">삭제된 댓글이에요</span>
      <ReplyButton onClick={onReply} label="삭제된 댓글에 답글" />
    </p>
  );
}

/** 시간 옆 "답글" 글자 버튼. 글자는 작아도 누르는 범위는 위아래로 넓힘 (button 은 globals 에서 font: inherit 이라 크기는 안쪽 span 에) */
function ReplyButton({ onClick, label }: { onClick: () => void; label: string }) {
  return (
    <Pressable press="none" onClick={onClick} aria-label={label} className="-my-2 px-1 py-2 text-sub hover:text-ink active:text-ink">
      <span className="text-xs font-medium">답글</span>
    </Pressable>
  );
}

function Counter({ length }: { length: number }) {
  if (length < COUNT_FROM) return null;
  return (
    <span className={`text-xs tabular-nums ${length > MAX ? "text-[#d6404e]" : "text-sub"}`}>
      {MAX - length}
    </span>
  );
}

/** 하단 고정 입력창. 모바일은 키보드 위에 붙고, PC 는 본문 아래에 달라붙음 */
function Composer({
  replyLabel,
  replyKey,
  onCancelReply,
  onSubmit,
  onEngage,
}: {
  /** "○○에게 답글". null 이면 일반 댓글 */
  replyLabel: string | null;
  /** 답글 대상이 바뀔 때마다 입력창 포커스 */
  replyKey: unknown;
  onCancelReply: () => void;
  onSubmit: (content: string) => Promise<void>;
  onEngage: () => void;
}) {
  const toast = useToast();
  const wrapRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const [mobile, setMobile] = useState(false);
  const [text, setText] = useState("");

  useEffect(() => {
    const mq = window.matchMedia("(max-width: 767px)");
    const sync = () => setMobile(mq.matches);
    sync();
    mq.addEventListener("change", sync);
    return () => mq.removeEventListener("change", sync);
  }, []);
  useKeyboardViewport(wrapRef, mobile);

  useEffect(() => {
    if (replyKey) inputRef.current?.focus();
  }, [replyKey]);

  const valid = text.trim().length > 0 && text.length <= MAX;

  // 입력창은 바로 비우고, 실패하면 쓴 내용을 되돌려 줌 (그 사이 새로 쓴 게 없을 때만)
  const submit = async () => {
    if (!valid) return;
    const content = text.trim();
    setText("");
    try {
      await onSubmit(content);
    } catch (e) {
      toast(errorMessage(e));
      setText((cur) => cur || content);
    }
  };

  return (
    <div
      ref={wrapRef}
      data-keyboard="closed"
      className="group pointer-events-none max-md:fixed max-md:inset-x-0 max-md:top-0 max-md:z-40 max-md:flex max-md:h-dvh max-md:items-end md:sticky md:bottom-0"
    >
      <div className="pointer-events-auto w-full border-t border-line bg-white/95 px-4 pb-3 pt-3 backdrop-blur max-md:pb-[calc(12px+var(--safe-bottom))] max-md:group-data-[keyboard=open]:pb-3 md:rounded-2xl md:border">
        {replyLabel && (
          <div className="mx-auto mb-2 flex max-w-2xl items-center gap-1.5 px-1 text-xs text-sub">
            <span className="min-w-0 truncate">{replyLabel}</span>
            <span aria-hidden>·</span>
            <Pressable press="none" onClick={onCancelReply} className="-my-2 py-2 font-medium hover:text-ink active:text-ink">
              취소
            </Pressable>
          </div>
        )}
        <div className="mx-auto flex max-w-2xl items-end gap-2">
          <textarea
            ref={inputRef}
            value={text}
            onChange={(e) => setText(e.target.value)}
            onFocus={onEngage}
            rows={1}
            placeholder={replyLabel ? "답글을 남겨 보세요" : "댓글을 남겨 보세요"}
            aria-label={replyLabel ? "답글 입력" : "댓글 입력"}
            className={`${inputClass} max-h-28 min-h-11 flex-1 resize-none py-2.5 text-[15px]`}
          />
          <div className="flex flex-col items-end gap-1">
            <Counter length={text.length} />
            <Button onClick={submit} disabled={!valid} size="md" className="shrink-0">
              등록
            </Button>
          </div>
        </div>
      </div>
    </div>
  );
}

function EditForm({ initial, onSubmit }: { initial: string; onSubmit: (content: string) => Promise<void> }) {
  const [text, setText] = useState(initial);
  const valid = text.trim().length > 0 && text.length <= MAX && text.trim() !== initial.trim();

  const submit = () => {
    if (valid) void onSubmit(text.trim());
  };

  return (
    <div className="flex flex-col gap-2">
      <textarea
        value={text}
        onChange={(e) => setText(e.target.value)}
        rows={4}
        autoFocus
        aria-label="댓글 수정"
        className={`${inputClass} resize-none text-[15px]`}
      />
      <div className="flex items-center justify-between">
        <Counter length={text.length} />
        <Button onClick={submit} disabled={!valid} size="md" className="ml-auto">
          저장
        </Button>
      </div>
    </div>
  );
}
