# 스토어 리뷰 요청 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 내 글에 상대 댓글이 보이는 순간, 새 버전 앱에서 공식 인앱 리뷰 팝업을 조건부로 띄운다.

**Architecture:** 웹이 조건(앱 버전·첫 사용 후 7일·마지막 요청 후 120일)을 localStorage 로 판단하고 브리지 메시지 `{ type: "requestReview" }` 를 보낸다. Android/iOS 셸은 그 메시지를 받아 OS 공식 API 만 호출한다.

**Tech Stack:** Next.js 15 / React 19 / SWR (웹), Kotlin + Play In-App Review `review-ktx` (Android), Swift + StoreKit `SKStoreReviewController` (iOS)

**Spec:** `docs/superpowers/specs/2026-11-29-store-review-prompt-design.md`

## Global Constraints
- 커스텀 별점/만족도 모달 금지 (리뷰 게이팅). OS 공식 팝업만.
- 상수: 첫 사용 후 `7`일, 재요청 간격 `120`일, 호출 지연 `1500`ms.
- localStorage 키: `ourtoday.review.firstSeen`, `ourtoday.review.lastAsked` (값: epoch ms 문자열).
- 새 앱 UA: `OurTodayApp/1.1 (android)` / `OurTodayApp/1.1 (ios)`. 웹은 `OurTodayApp/(\d+)\.(\d+)` 가 1.1 이상일 때만 요청.
- Android `versionCode` 2→3, `versionName` 1.1.0→1.2.0. iOS `MARKETING_VERSION` 1.0.2→1.1.0, `CURRENT_PROJECT_VERSION` 3→4.
- UI 에 이모티콘 금지 (이번 작업은 UI 추가 없음).
- 웹에는 테스트 프레임워크가 없다 — 새로 들이지 않는다. 검증은 `tsc`·`lint`·브라우저 UA 오버라이드로.

## Review Focus
- 웹 브라우저(앱 아님)·구버전 앱(UA 1.0): 요청도 기록도 하지 않아야 함 → Task 1 Step 3 확인 항목
- 내 글에 **내 댓글만** 있을 때: 요청하지 않아야 함 → Task 1 Step 3
- 상대 글 상세에 들어갔을 때: 요청하지 않아야 함 → Task 1 Step 3
- 같은 화면 재렌더·SWR 재검증으로 여러 번 호출: 한 세션 한 번만, `lastAsked` 기록 후엔 120일간 차단 → Task 1 Step 3
- 1.5초 안에 화면을 벗어남: 타이머 취소, 요청 안 함 → Task 1 Step 3
- localStorage 접근 실패(사파리 프라이빗 등): 예외 없이 아무것도 안 함 → Task 1 구현(try/catch)

---

### Task 1: 웹 — 조건 판단과 트리거

**Files:**
- Create: `web/src/lib/review.ts`
- Modify: `web/src/lib/native.ts` (NativeMessage 유니온에 `{ type: "requestReview" }` 추가)
- Modify: `web/src/components/Session.tsx` (로그인 세션 로드 시 `markFirstSeen()` 1회)
- Modify: `web/src/components/CommentSection.tsx` (prop `postAuthorId: string` 추가, 트리거)
- Modify: `web/src/app/(main)/posts/[id]/page.tsx:50` (`<CommentSection postId={id} postAuthorId={data.author.id} />`)

**Interfaces:**
- Produces: `markFirstSeen(): void` — 키가 없을 때만 현재 시각 저장
- Produces: `canRequestReview(now?: number): boolean` — UA 버전 ≥ 1.1 && firstSeen 존재 && now-firstSeen ≥ 7일 && (lastAsked 없음 || now-lastAsked ≥ 120일). 모든 localStorage 접근은 try/catch, 실패 시 false
- Produces: `requestReview(): void` — `canRequestReview()` 재확인 → `postNative({ type: "requestReview" })` 가 true 면 `lastAsked` 저장
- 브리지 메시지 계약: `{ type: "requestReview" }` (필드 없음) — Task 2·3 이 처리

- [ ] **Step 1: `review.ts` 작성 + `native.ts` 타입 추가 + `Session.tsx` 에서 `markFirstSeen()` 호출**
  - 상수는 파일 상단 `const FIRST_USE_DAYS = 7`, `RE_ASK_DAYS = 120`, `export const REVIEW_DELAY_MS = 1500`.
- [ ] **Step 2: `CommentSection` 트리거**
  - `useEffect` 의존성 `[data, postAuthorId, me.id]`: `postAuthorId === me.id && data?.some(c => c.author.id !== me.id && !c.id.startsWith(PENDING_PREFIX)) && canRequestReview()` 이면 `setTimeout(requestReview, REVIEW_DELAY_MS)`, cleanup 에서 `clearTimeout`. 컴포넌트 내 `useRef` 플래그로 마운트당 1회.
- [ ] **Step 3: 검증**
  - Run: `cd web && npx tsc --noEmit && npm run lint` → 에러 0
  - 로컬 `npm run dev` + 브라우저 DevTools 에서 UA 를 `... OurTodayApp/1.1 (android)` 로 오버라이드, `window.OurTodayNative = { postMessage: m => console.log("NATIVE", m) }` 주입, `localStorage["ourtoday.review.firstSeen"] = String(Date.now() - 8*864e5)` 설정 후 확인:
    - 내 글 + 상대 댓글 → 약 1.5초 후 콘솔 `NATIVE {"type":"requestReview"}` 1회, `lastAsked` 저장됨
    - 새로고침 → 다시 안 뜸 (120일 차단)
    - `lastAsked` 지우고: 상대 글 / 내 댓글만 있는 내 글 / UA `OurTodayApp/1.0` / UA 앱 아님 / 1초 안에 뒤로가기 → 모두 콘솔 출력 없음, `lastAsked` 없음
- [ ] **Step 4: Commit** — `git commit -m "feat(web): 내 글에 상대 댓글이 보이면 스토어 리뷰 요청"`

### Task 2: Android — `requestReview` 처리

**Files:**
- Modify: `mobile/android/app/build.gradle.kts` (의존성 `implementation("com.google.android.play:review-ktx:2.0.2")`, versionCode 3 / versionName 1.2.0)
- Modify: `mobile/android/app/src/main/java/app/ourtoday/NativeBridge.kt` (Handler 에 `fun onRequestReview()`, when 에 `"requestReview" -> handler.onRequestReview()`)
- Modify: `mobile/android/app/src/main/java/app/ourtoday/MainActivity.kt:165` (UA `OurTodayApp/1.1 (android)`, `onRequestReview()` 구현)
- Modify: `mobile/android/app/proguard-rules.pro` (필요 시 — Play 라이브러리는 consumer rules 포함이라 보통 불필요)

**Interfaces:**
- Consumes: 브리지 메시지 `{ type: "requestReview" }`
- `onRequestReview()`: `ReviewManagerFactory.create(this).requestReviewFlow()` 성공 시 `launchReviewFlow(this, info)`, 실패는 로그만

- [ ] **Step 1: 위 변경 적용**
- [ ] **Step 2: 검증** — Run: `cd mobile/android && ./gradlew assembleDebug` → BUILD SUCCESSFUL. `./gradlew lint` 새 경고 없음
- [ ] **Step 3: 실기기 확인 (사용자)** — 실제 팝업은 Play 에서 받은 빌드에서만 뜸 → 내부 테스트 트랙 업로드 후 확인. 디버그 빌드에선 크래시 없이 무시되면 통과
- [ ] **Step 4: Commit** — `git commit -m "feat(android): 인앱 리뷰 브리지 (requestReview), 1.2.0"`

### Task 3: iOS — `requestReview` 처리

**Files:**
- Modify: `mobile/ios/OurToday/WebViewController.swift:101` (switch 에 `case "requestReview":` → `if let scene = view.window?.windowScene { SKStoreReviewController.requestReview(in: scene) }`, `import StoreKit`)
- Modify: `mobile/ios/OurToday/AppConfig.swift:12` (UA `OurTodayApp/1.1 (ios)`)
- Modify: `mobile/ios/project.yml` (MARKETING_VERSION 1.1.0, CURRENT_PROJECT_VERSION 4) → `xcodegen generate`

- [ ] **Step 1: 위 변경 적용**
- [ ] **Step 2: 검증** — Run: `cd mobile/ios && xcodegen generate && xcodebuild -project OurToday.xcodeproj -scheme OurToday -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build` → BUILD SUCCEEDED. 시뮬레이터 개발 빌드에서는 팝업이 항상 뜸(TestFlight 에선 안 뜸)
- [ ] **Step 3: Commit** — `git commit -m "feat(ios): 인앱 리뷰 브리지 (requestReview), 1.1.0"`

### Task 4: 문서

**Files:**
- Modify: `mobile/README.md` 브리지 표에 `| requestReview | — | OS 공식 리뷰 팝업 (표시 여부는 OS 가 결정) |` 추가, UA 예시 `1.1` 로 갱신

- [ ] **Step 1: 적용 후 Commit** — `git commit -m "docs(mobile): requestReview 브리지 문서화"`
