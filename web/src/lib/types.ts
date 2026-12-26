import type { PickedLocation } from "@/lib/kakaoMap";
export type UUID = string;

export type OnboardingStatus = "NEED_PROFILE" | "NO_COUPLE" | "PENDING_INVITE" | "CONNECTED";

export type EmojiType = "HEART" | "LAUGH" | "SURPRISE" | "SAD" | "FIRE";

export interface User {
  id: UUID;
  nickname: string;
  /** 직접 올린 사진 → 카카오 사진 → null 순 */
  profileImageUrl: string | null;
  /** 직접 올린 사진이 있는지 (사진 삭제 버튼 표시용) */
  hasCustomProfileImage: boolean;
  kakaoId: string;
  profileCompleted: boolean;
  createdAt: string;
  hasCouple: boolean;
}

export interface CoupleMember {
  id: UUID;
  nickname: string;
  profileImageUrl: string | null;
}

export interface Couple {
  id: UUID;
  startedAt: string;
  status: "PENDING" | "CONNECTED" | "BROKEN";
  members: CoupleMember[];
}

export interface InviteResponse {
  inviteCode: string;
  expiresAt: string;
}

export interface PostImage {
  /** 원본 (크게 보기용) */
  url: string;
  /** 피드·목록용 작은 사진. 썸네일 없는 예전 사진은 url 과 같음 (구버전 서버면 없음) */
  thumbnailUrl?: string;
  imageKey: string;
  order: number;
}

export interface ReactionSummary {
  emojiType: EmojiType;
  count: number;
  reactedByMe: boolean;
}

export interface Post {
  id: UUID;
  author: { id: UUID; nickname: string; profileImageUrl: string | null };
  content: string;
  postedDate: string;
  images: PostImage[];
  location: PickedLocation | null;
  reactions: ReactionSummary[];
  commentCount: number;
  recentComments: Comment[];
  createdAt: string;
  updatedAt: string;
}

export interface Comment {
  id: UUID;
  /** 답글이면 최상위 댓글 id (서버가 한 단계로 맞춤) */
  parentId: UUID | null;
  /** 답글이 남아 있어 자리만 남은 삭제 댓글. content 는 "" */
  deleted: boolean;
  author: Post["author"];
  content: string;
  createdAt: string;
  updatedAt: string;
}

export interface Page<T> {
  content: T[];
  page: { size: number; number: number; totalElements: number; totalPages: number };
}

export interface Memories {
  today: string;
  memories: { year: number; posts: Post[] }[];
}

export interface CalendarMemo {
  id: UUID;
  date: string;
  title: string;
  description: string | null;
  color: string | null;
  location: PickedLocation | null;
  author: { id: UUID; nickname: string };
  createdAt: string;
  updatedAt: string;
}

export interface BucketItem {
  id: UUID;
  title: string;
  description: string | null;
  targetDate: string | null;
  completed: boolean;
  completedPostId: UUID | null;
  completedAt: string | null;
  createdBy: { id: UUID; nickname: string };
  createdAt: string;
}

export interface MemberStats {
  totalPosts: number;
  thisMonthPosts: number;
  consecutiveDays: number;
  totalMemos: number;
  totalReactionsGiven: number;
}

export interface CoupleStats {
  me: MemberStats;
  partner: MemberStats;
  couple: { daysTogether: number; firstPostDate: string | null };
}

export interface Settings {
  notifyMemoryToday: boolean;
  notifyPartnerPost: boolean;
  notifyReaction: boolean;
  notifyComment: boolean;
  notifyCalendarMemo: boolean;
}

export interface PresignedUrl {
  uploadUrl: string;
  imageKey: string;
  expiresInSec: number;
  /** thumbnailContentLength 를 보냈을 때만 */
  thumbnailUploadUrl?: string | null;
}
