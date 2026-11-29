import { postNative } from "./native";

/** 스토어 리뷰 요청 조건. OS 팝업만 사용 (자체 평점 모달 없음) */
const FIRST_USE_DAYS = 7;
const RE_ASK_DAYS = 120;
/** 상대 댓글이 보인 뒤 팝업까지 잠깐 기다림 */
export const REVIEW_DELAY_MS = 1500;

const FIRST_SEEN_KEY = "ourtoday.review.firstSeen";
const LAST_ASKED_KEY = "ourtoday.review.lastAsked";
const DAY_MS = 86_400_000;

/** 앱 UA "OurTodayApp/1.1" 이상만 requestReview 메시지를 처리함 */
function supportsReview(): boolean {
  if (typeof navigator === "undefined") return false;
  const m = /OurTodayApp\/(\d+)\.(\d+)/.exec(navigator.userAgent);
  if (!m) return false;
  const major = Number(m[1]);
  const minor = Number(m[2]);
  return major > 1 || (major === 1 && minor >= 1);
}

function readTime(key: string): number | null {
  const raw = localStorage.getItem(key);
  if (raw === null) return null;
  const n = Number(raw);
  return Number.isFinite(n) && n > 0 ? n : null;
}

/** 처음 쓴 시각 기록 (이미 있으면 그대로) */
export function markFirstSeen(): void {
  try {
    if (localStorage.getItem(FIRST_SEEN_KEY) === null) localStorage.setItem(FIRST_SEEN_KEY, String(Date.now()));
  } catch {
    // 저장소를 못 쓰면 리뷰 요청도 안 함
  }
}

export function canRequestReview(now: number = Date.now()): boolean {
  if (!supportsReview()) return false;
  try {
    const firstSeen = readTime(FIRST_SEEN_KEY);
    if (firstSeen === null || now - firstSeen < FIRST_USE_DAYS * DAY_MS) return false;
    const lastAsked = readTime(LAST_ASKED_KEY);
    return lastAsked === null || now - lastAsked >= RE_ASK_DAYS * DAY_MS;
  } catch {
    return false;
  }
}

/** 조건을 다시 확인하고 앱에 요청. 앱이 받았을 때만 마지막 요청 시각을 남김 */
export function requestReview(): void {
  if (!canRequestReview()) return;
  if (!postNative({ type: "requestReview" })) return;
  try {
    localStorage.setItem(LAST_ASKED_KEY, String(Date.now()));
  } catch {
    // 기록 실패는 무시
  }
}
