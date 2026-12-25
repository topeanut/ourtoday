# 댓글 답글(대댓글) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 댓글 아래 한 단계 답글 묶음(인스타그램식)을 만들고, 답글 있는 댓글 삭제 시 "삭제된 댓글이에요" 자리를 남긴다.

**Architecture:** `Comment` 에 `parentId`·`deleted` 를 더하고 API 는 평평한 배열을 그대로 돌려준다. 묶음은 웹의 순수 함수 `groupComments()` 가 만든다. 알림은 발송 조건을 그대로 두고 문구만 우선순위로 고른다.

**Tech Stack:** Spring Boot 3 / JPA (`ddl-auto: update`) / JUnit + MockMvc, Next.js (App Router) + Tailwind v4 + SWR

**Spec:** `docs/superpowers/specs/2026-12-25-comment-replies-design.md`

## Global Constraints

- 답글은 한 단계만: 저장되는 `parentId` 는 항상 최상위 댓글 ID
- 삭제 자리 문구: `삭제된 댓글이에요`
- 알림 문구: `{이름}{이/가} 내 댓글에 답글을 남겼어요` (기존 `Josa.iGa` 사용), 기존 두 문구는 그대로
- 이모티콘 문자 금지, 아이콘은 `web/src/components/Icons.tsx` SVG 만
- 내용 최대 200자(`Comment.CONTENT_MAX_LENGTH`) 그대로
- 에러 형식은 `API-CONVENTIONS.md`, 명세는 `API.md`

## Review Focus

- 답글이 있던 댓글이 삭제 표시된 뒤 마지막 답글까지 지우면 빈 자리가 사라져야 함 — Task 2 테스트
- 탈퇴로 부모 댓글이 완전히 사라진 답글도 화면에서 "삭제된 댓글이에요" 자리 아래 묶여야 함(고아 답글이 최상위로 튀어나오면 안 됨) — Task 5 `groupComments` 확인
- 삭제 표시 자리에는 수정·삭제 메뉴가 뜨면 안 되고, 답글 버튼은 남아야 함 — Task 5
- 피드 카드와 상세의 댓글 수가 같아야 함(둘 다 삭제 자리 제외) — Task 3 테스트 + Task 5
- 다른 글의 댓글 ID 를 `parentId` 로 보내면 404 — Task 1 테스트

---

### Task 1: 답글 작성 (엔티티·요청·응답)

**Files:**
- Modify: `api/src/main/java/com/ourtoday/api/comment/Comment.java`
- Modify: `api/src/main/java/com/ourtoday/api/comment/dto/CommentCreateRequest.java`
- Modify: `api/src/main/java/com/ourtoday/api/comment/dto/CommentResponse.java`
- Modify: `api/src/main/java/com/ourtoday/api/comment/CommentService.java`
- Modify: `api/src/main/java/com/ourtoday/api/comment/CommentController.java`
- Modify: `api/src/main/java/com/ourtoday/api/push/event/CommentCreatedEvent.java`
- Test: `api/src/test/java/com/ourtoday/api/comment/CommentFlowTest.java`

**Interfaces:**
- Produces:
  - `Comment`: 필드 `UUID parentId` (nullable, 컬럼 `parent_id`, 인덱스 `idx_comments_parent`), `boolean deleted` (컬럼 `deleted`, `columnDefinition = "boolean not null default false"`). `static Comment create(UUID postId, UUID authorId, String content, UUID parentId)`, `boolean isReply()`, `void markDeleted()` (deleted=true, content="")
  - `CommentCreateRequest(String content, UUID parentId)` — parentId 선택
  - `CommentResponse` 에 `UUID parentId`, `boolean deleted` 추가 (순서: id, parentId, author, content, deleted, createdAt, updatedAt)
  - `CommentService.create(UUID userId, UUID postId, String content, UUID parentId)`; 기존 3인자 `create` 는 `parentId=null` 로 위임해 유지(알림 테스트가 사용)
  - `CommentCreatedEvent(UUID postId, UUID commenterId, UUID parentId)`

- [ ] **Step 1: 실패하는 테스트 작성** (`CommentFlowTest`, 헬퍼 `reply(String token, String parentId, String content)` 추가 — body `{content, parentId}`)
  - `답글을_달면_parentId_가_붙는다`: 상대 댓글 A 작성 → 내가 A 에 답글 → 목록 `$[1].parentId == A`, `$[0].parentId` 는 null, `$[1].deleted == false`
  - `답글에_답글을_달면_같은_최상위로_붙는다`: A → 답글 R → R 을 parentId 로 답글 → 저장된 parentId == A
  - `다른_기록의_댓글을_부모로_하면_404`: `otherPostId` 에 쓴 댓글 ID 를 parentId 로 → 404
- [ ] **Step 2: 실행해 실패 확인** — `cd api && ./gradlew test --tests '*CommentFlowTest'` → 새 3개 FAIL (`parentId` 필드 없음)
- [ ] **Step 3: 구현** — 부모 조회는 `commentRepository.findById(parentId).filter(c -> c.getPostId().equals(postId))`, 없으면 `BusinessException(ErrorCode.NOT_FOUND, "댓글을 찾을 수 없습니다.")`. 부모가 답글이면 `parent.getParentId()` 사용. 삭제 표시된 부모에도 허용. 이벤트에 저장된 parentId 실음. Controller 는 `request.parentId()` 전달
- [ ] **Step 4: 실행해 통과 확인** — 같은 명령, 전체 PASS
- [ ] **Step 5: 커밋** — `feat(api): 댓글에 답글 달기 (한 단계)`

### Task 2: 삭제 자리 남기기·정리, 삭제 자리 수정 금지

**Files:**
- Modify: `api/src/main/java/com/ourtoday/api/comment/CommentService.java`
- Modify: `api/src/main/java/com/ourtoday/api/comment/CommentRepository.java`
- Test: `api/src/test/java/com/ourtoday/api/comment/CommentFlowTest.java`

**Interfaces:**
- Consumes: Task 1 의 `Comment.markDeleted()`, `isReply()`, `getParentId()`
- Produces: `CommentRepository.existsByParentId(UUID parentId)`, `existsByParentIdAndAuthorId(UUID parentId, UUID authorId)` (Task 4 사용)

- [ ] **Step 1: 실패하는 테스트**
  - `답글_있는_댓글을_지우면_자리가_남는다`: 내 댓글 A, 상대 답글 R → A 삭제 204 → 목록 길이 2, `$[0].deleted == true`, `$[0].content == ""`, `$[1].content` 그대로
  - `답글_없는_댓글은_완전히_지워진다`: 기존 삭제 테스트가 그대로 통과하는지 확인 (목록 0)
  - `삭제_자리의_마지막_답글을_지우면_자리도_사라진다`: 위 상태에서 상대가 R 삭제 → 목록 0
  - `삭제_자리는_수정할_수_없다`: 삭제 표시된 A 를 내가 PATCH → 404
  - `삭제_자리는_다시_지워도_204`: 삭제 표시된 A 를 내가 다시 DELETE → 204, 목록 변화 없음 (Claude 판단: 멱등)
- [ ] **Step 2: 실행해 실패 확인** — `./gradlew test --tests '*CommentFlowTest'`
- [ ] **Step 3: 구현** — `delete`: 최상위이고 `existsByParentId(id)` 면 `markDeleted()`, 아니면 `delete`. 지운 게 답글이면 flush 후 부모가 `deleted` 이고 `!existsByParentId(parentId)` 면 부모도 delete. `update`: `findOwned` 결과가 deleted 면 NOT_FOUND
- [ ] **Step 4: 통과 확인**
- [ ] **Step 5: 커밋** — `feat(api): 답글 있는 댓글은 삭제 자리로 남기고 마지막 답글 삭제 시 정리`

### Task 3: 피드 미리보기·개수·내보내기에서 삭제 자리 제외

**Files:**
- Modify: `api/src/main/java/com/ourtoday/api/post/PostService.java:289,304-306,343,354`
- Modify: `api/src/main/java/com/ourtoday/api/account/ExportService.java:165-167` (+ 댓글을 맵으로 쓰는 곳에 `parentId` 추가)
- Modify: `API.md`, `CommentController` `@Tag` 설명 ("대댓글 없음" → "한 단계 답글")
- Test: `api/src/test/java/com/ourtoday/api/comment/CommentFlowTest.java` (기존 피드 미리보기 테스트 옆)

**Interfaces:**
- Consumes: `Comment.isDeleted()`

- [ ] **Step 1: 실패하는 테스트** — `피드는_삭제_자리를_세지도_보여주지도_않는다`: 내 댓글 A, 상대 답글 R, A 삭제 → `GET /api/v1/posts` 해당 글 `commentCount == 1`, `recentComments.length() == 1`, `recentComments[0].parentId == A`
- [ ] **Step 2: 실패 확인**
- [ ] **Step 3: 구현** — `loadComments` 결과에서 deleted 를 걸러 개수·`recent()` 에 씀. 내보내기도 deleted 제외, 항목에 `parentId`
- [ ] **Step 4: 통과 확인** — `./gradlew test` 전체 PASS (내보내기 테스트 포함)
- [ ] **Step 5: 커밋** — `feat(api): 피드 미리보기·개수·내보내기에서 삭제된 댓글 자리 제외`

### Task 4: 답글 알림 문구

**Files:**
- Modify: `api/src/main/java/com/ourtoday/api/push/PushNotifier.java:107-133`
- Test: `api/src/test/java/com/ourtoday/api/push/PushNotifierTest.java`

**Interfaces:**
- Consumes: `CommentCreatedEvent.parentId()`, `CommentService.create(.., parentId)`, `CommentRepository.existsByParentIdAndAuthorId`

- [ ] **Step 1: 실패하는 테스트** (a=민지 tokenA, b=지호)
  - `내_댓글에_상대가_답글을_달면_답글_문구`: b 의 기록에 a 댓글 C → b 가 C 에 답글 → tokenA 로 `"지호가 내 댓글에 답글을 남겼어요"`
  - `내_기록이고_내_댓글_묶음이면_답글_문구가_우선`: a 의 기록에 a 댓글 C → b 가 C 에 답글 → `"지호가 내 댓글에 답글을 남겼어요"`
  - `내_답글이_있는_묶음에_답하면_답글_문구`: a 기록, b 댓글 C, a 가 C 에 답글, b 가 C 에 또 답글 → `"지호가 내 댓글에 답글을 남겼어요"` (3분 중복 방지 넘기려 `clock.advance` 4분)
  - `내_기록의_상대_묶음에_상대가_답하면_기록_문구`: a 기록, b 댓글 C, b 가 C 에 답글(중복 방지 넘김) → `"지호가 내 기록에 댓글을 남겼어요"`
  - `다른_묶음에만_내_댓글이_있으면_기존_답했어요_문구`: b 기록, a 댓글 D, b 댓글 C, b 가 C 에 답글(중복 방지 넘김) → `"지호가 댓글에 답했어요"`
  - 미발송(우선순위 4)은 기존 `내가_댓글_안_단_상대_기록에_상대가_댓글을_달면_안_간다` 로 충분
- [ ] **Step 2: 실패 확인** — `./gradlew test --tests '*PushNotifierTest'`
- [ ] **Step 3: 구현** — 발송 조건 코드는 그대로. 문구 선택 전 `inThread = event.parentId() != null && (parent 작성자 == partner || existsByParentIdAndAuthorId(parentId, partner))`. 부모 조회는 `commentRepository.findById`. 우선순위: inThread → partnersPost → 기존 "댓글에 답했어요"
- [ ] **Step 4: 통과 확인**
- [ ] **Step 5: 커밋** — `feat(push): 내 댓글에 답글이 달리면 답글 알림 문구`

### Task 5: 웹 — 답글 묶음 화면

**Files:**
- Create: `web/src/lib/commentThreads.ts`
- Modify: `web/src/lib/types.ts:68-74` (`Comment` 에 `parentId: UUID | null; deleted: boolean`)
- Modify: `web/src/components/CommentSection.tsx`
- Modify: `web/src/components/PostCard.tsx:130-145`
- Modify: `web/src/components/Icons.tsx` (답글 화살표 `ReplyIcon`, 기존 stroke 스타일)

**Interfaces:**
- Consumes: API 응답 `parentId`, `deleted`; 작성 요청 `{ content, parentId? }`
- Produces: `export interface CommentThread { root: Comment | null; rootId: UUID; replies: Comment[] }`, `export function groupComments(list: Comment[]): CommentThread[]` (최상위 오래된 순 유지, 부모가 목록에 없는 답글은 `root: null` 묶음으로 첫 답글 위치에), `export function visibleCount(list: Comment[]): number` (deleted 제외)

- [ ] **Step 1: `commentThreads.ts` 구현** — 위 시그니처. 루트가 deleted 이거나 null 이면 화면에서 "삭제된 댓글이에요" 자리
- [ ] **Step 2: `CommentSection` 렌더 교체**
  - 헤더 숫자 `visibleCount(data)`
  - 묶음: 루트(32px 아바타) 아래 답글 `pl-11`, 24px 아바타
  - 이름·시간 옆 "답글" 텍스트 버튼 → 상태 `replyTo: { rootId, nickname }` 설정, `Composer` 위에 `{nickname}에게 답글 · 취소` 줄, textarea 포커스. 답글에서 눌러도 `rootId` 는 그 묶음 루트(서버도 정규화하지만 pending 위치를 위해)
  - 삭제 자리: 아바타·이름·메뉴 없이 `text-sub` "삭제된 댓글이에요", 답글 버튼은 유지
  - 작성 시 body 에 `parentId: replyTo?.rootId`, pending 항목도 `parentId` 를 넣어 같은 묶음 끝에 보이게. 성공·취소 시 `replyTo` 초기화
  - 삭제 확인창: 답글이 있는 최상위면 "답글은 그대로 남아요" 한 줄 추가 (Claude 판단)
- [ ] **Step 3: `PostCard` 미리보기** — `parentId` 가 있으면 이름 앞에 `ReplyIcon`(h-3.5) + 화면 읽기용 "답글". 숫자는 서버 `commentCount` 그대로
- [ ] **Step 4: 린트·타입** — `cd web && npx eslint src && npx tsc --noEmit` → 오류 0
- [ ] **Step 5: 로컬 확인** — `bash ops/local.sh` 실행 후 `http://localhost:3100` 에서 민지/지호로 로그인해 확인: 답글 작성, 답글의 답글이 같은 묶음 끝, 답글 있는 댓글 삭제 → 자리 남음, 마지막 답글 삭제 → 자리 사라짐, 피드 카드 "답글" 표시와 숫자 일치. 모바일 폭(390px) 스크린샷
- [ ] **Step 6: 커밋** — `feat(web): 댓글 답글 묶음·답글 달기·삭제된 댓글 자리`

### Task 6: 마무리

- [ ] **Step 1:** `cd api && ./gradlew test` 전체 PASS, `cd web && npx eslint src && npx tsc --noEmit && BACKEND_ORIGIN=http://localhost:8080 npx next build` 성공
- [ ] **Step 2:** `PLAN.md` 의 댓글/대댓글 배제 문구를 "한 단계 답글 허용" 으로 수정, 커밋 `docs: 대댓글 허용 반영`
- [ ] **Step 3:** 배포 순서 — 서버(API) 먼저 배포 후 웹. 구 웹은 새 필드를 무시하므로 안전. 배포는 사용자 승인 후
