# 위치 공유 법 요건 보완 (Part A-5) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Steps use `- [ ]`.

**Goal:** 위치 공유를 다시 켜기 전에 위치정보법 요건을 앱 동작에 반영한다 — 약관 동의, 제공사실 확인자료 기록 확대·1년 보관, 연인에게 제공한 사실 통보(30일 요약 또는 매회), 본인 경로 열람·삭제, 위치 동의 철회(전부 삭제).

**전제:** 위치 공유 스위치는 계속 꺼져 있음(서버 `app.location.sharing-enabled=false` 이면 위치 API 404, 웹 `LOCATION_SHARING_ENABLED=false`). 테스트는 `src/test/resources/application.yml` 에서 켜진 상태. 이번 작업도 스위치 뒤에서만 동작하므로 배포해도 사용자에게 안 보인다. 네이티브 변경 없음(통보는 기존 일반 푸시 경로 `PushDispatcher.sendToUsers` 사용).

**참고 문서(저장소 밖):** `~/Desktop/project/ourtoday-legal/` — 약관 초안(02), 준비현황(00). 사업자 정보 빈칸이 있으므로 약관 페이지에는 placeholder 그대로 두고 스위치로 숨긴다.

## Global Constraints

- **AccessKind enum 에 값을 추가하지 말 것.** 운영 Postgres 는 enum 컬럼에 check 제약이 있어 새 값이면 insert 가 깨진다. 대략 위치·하루 경로 제공 기록은 기존 `COARSE`, 정밀은 `PRECISE`.
- 새 컬럼은 nullable(또는 기본값 있는 primitive 피하기), 새 테이블은 `ddl-auto: update` 가 만든다. 기존 컬럼 타입 변경 금지.
- 위치 좌표·경로는 기존 암호화 컨버터(`EncryptedDoubleConverter`, `EncryptedStringConverter`) 그대로 사용. 통보 문구에 좌표를 넣지 말 것.
- 모든 새 위치 API 는 `LocationController` 안에(또는 같은 스위치 검사를 받게) — 스위치 꺼지면 404.
- 시작 시(ApplicationReadyEvent) 예외로 앱이 죽는 코드 금지. 스케줄 작업은 예외를 잡고 로그.
- 기존 컨벤션: 컨트롤러 얇게, 서비스에 `@Transactional`, DTO record + validation, 에러코드는 기존 `ErrorCode` 만, Clock 주입, KST 경계, 한국어 주석. 테스트는 MockMvc 통합 테스트(기존 Location*FlowTest 패턴), H2.
- 웹: Next.js App Router + SWR, `ui.tsx` 컴포넌트, 이모지 대신 `Icons.tsx` SVG, lint 0 + `BACKEND_ORIGIN=http://localhost:8080 npm run build` 통과. 새 화면은 `LOCATION_SHARING_ENABLED` 로 숨김.
- 빌드 체크: `cd api && TZ=UTC ./gradlew test -Duser.timezone=UTC` + `./gradlew check`.

## 설계 요약

| 요건 | 동작 |
|---|---|
| 약관 동의 | 공유를 **켤 때** `termsAgreed=true`(만 14세 이상 확인 포함) 필수. 없으면 400 `VALIDATION_FAILED`. 동의 시각·약관 버전·`batchNotice`(30일 모아 받기 여부)를 `LocationShare` 에 저장 |
| 확인자료 기록 | 상대가 내 위치를 받을 때마다 `LocationAccessLog` 기록. `GET /partner` 가 실제 좌표를 돌려줄 때 `COARSE`, `GET /track` 이 경로(점 1개 이상)를 돌려줄 때 `COARSE`, 정밀 요청은 기존대로 `PRECISE`. 폴링(25초)마다 쌓이지 않게 **같은 viewer→target·kind 는 10분에 1행**만 |
| 확인자료 보관 | 1년 지난 기록 매일 자동 삭제 |
| 제공 통보 | `batchNotice=true`: 매일 스케줄이 "마지막 통보(또는 동의 시각) 이후 30일 지난" 사용자에게 지난 기간 제공 내역(받는 사람 닉네임·횟수·목적)을 푸시 1건 + 알림함 저장. 제공 0건이면 안 보냄. `batchNotice=false`: 확인자료 1행이 새로 기록될 때마다 즉시 푸시 + 알림함 |
| 알림함 | `GET /location/notices` — 내 통보 목록(최근순) |
| 본인 경로 | `GET /location/my-track?date=` (내 요약 → 없으면 내 원본), `GET /location/my-track/dates?from=&to=` (기록 있는 날짜 목록), `DELETE /location/my-track?date=` (그날 요약+원본 삭제), `DELETE /location/my-track` (내 경로 전부 삭제) |
| 동의 철회 | `DELETE /location/consent` — 공유 끔 + 내 원본·요약·정밀 요청·공유 이력·**내가 대상인 확인자료**·내 알림함·동의 정보 전부 삭제. 상대에게 정밀 해제(off) 처리 |

---

### Task 1: 동의 저장 + 확인자료 기록 확대 + 1년 보관 (서버)

**Files:** `location/LocationShare.java`(동의 필드), `location/dto/SharingRequest.java`(필드 추가), `location/LocationService.java`(setSharing·getPartnerLocation·getTrack), `location/LocationAccessLogRepository.java`, `location/LocationCleanupScheduler.java`, 테스트.

- `SharingRequest(@NotNull Boolean enabled, Boolean termsAgreed, Boolean batchNotice)` — 켜기(true)일 때 `termsAgreed != true` 면 400. 끌 때는 무시.
- `LocationShare` 에 `termsAgreedAt`(Instant, nullable), `termsVersion`(String, nullable, 상수 `LOCATION_TERMS_VERSION = "2026-12"`), `batchNotice`(Boolean, nullable → null 은 false 취급), `lastNoticeAt`(Instant, nullable — Task 2 에서 사용). 켤 때마다 동의 정보 갱신.
- `SharingResponse` 에 `batchNotice` 추가해도 됨(웹 표시용). 기존 필드 유지.
- 확인자료: `recordProvision(viewerId, targetId, kind)` — `existsByViewerIdAndTargetIdAndKindAndStartedAtAfter(…, now-10분)` 이면 skip, 아니면 저장하고 **새로 기록됐는지 boolean 반환**(Task 2 매회 통보 훅). getPartnerLocation: 상대 공유 중 + latest 있을 때만. getTrack: path 비어 있지 않을 때만. 정밀은 기존 저장을 이 헬퍼로 통일(정밀은 10분 중복 제거 없이 매번 기록해도 됨 — 기존 테스트 유지).
- 스케줄: 기존 04:30 정리에 `deleteByStartedAtBefore(now-365일)` 추가 (예외 잡고 로그).
- 테스트: 켜기에 termsAgreed 없으면 400 / 있으면 저장 / 대략 위치 조회 시 COARSE 기록, 10분 안 재조회는 1행, 10분 후 2행 / 공유 꺼진 상대·좌표 없음은 기록 안 함 / 경로 조회 기록 / 1년 지난 확인자료 삭제.
- 커밋: `feat(api): 위치 약관 동의 저장, 제공사실 기록 확대(대략 위치·경로), 확인자료 1년 보관`

### Task 2: 제공 통보 — 30일 요약 / 매회 + 알림함 (서버)

**Files (new):** `location/LocationNotice.java`(id, user_id, period_from, period_to, message text, created_at; index user_id+created_at), `LocationNoticeRepository.java`, `LocationNoticeService.java`(또는 LocationService 내부), `LocationNoticeScheduler.java`, `dto/LocationNoticeResponse.java`. Modify: `LocationService`(Task 1 의 recordProvision 이 true 면 매회 통보), `LocationController`(`GET /notices`).

- 문구(좌표 없음): 요약 `"지난 {N}일 동안 {닉네임}님에게 위치가 {count}번 제공됐어요 (목적: 연인 위치 공유)"` (받는 사람이 여럿이면 쉼표로). 매회 `"{닉네임}님에게 {대략 위치|이동 경로|정확한 위치}가 제공됐어요 ({HH:mm}, 목적: 연인 위치 공유)"`. 닉네임 없으면 "연인".
- 푸시: `PushDispatcher.sendToUsers(List.of(targetId), new PushMessage(message, "/location", "location_notice"))`. 푸시 실패해도 알림함 저장은 남김.
- 스케줄(매일 10:00 KST): `batchNotice=true` 인 공유 행 중 `기준시각 = lastNoticeAt ?? termsAgreedAt` 에서 30일 지난 사용자 → 기준시각~지금 사이 target=본인 확인자료를 viewer 별로 집계 → 1건 이상이면 알림함+푸시, `lastNoticeAt=now`(0건이어도 갱신). 공유 꺼진 사용자도 기간 내 제공이 있었으면 보냄.
- `GET /location/notices` → 최근 50개.
- 테스트: 30일 안 됐으면 안 보냄 / 지나면 집계·알림함·푸시(FakePushSender) / 0건이면 안 보내고 lastNoticeAt 갱신 / batchNotice=false 면 기록 때마다 즉시 / notices 조회.
- 커밋: `feat(api): 위치 제공 사실 통보 (30일 요약·매회) + 알림함`

### Task 3: 본인 경로 열람·삭제 + 위치 동의 철회 (서버)

**Files:** `LocationController`, `LocationService`, repositories(삭제 메서드), `dto/TrackDatesResponse.java`, 테스트.

- `GET /my-track?date=`: 내 요약(커플 무관 — 본인 기록) → 없으면 내 원본. `GET /my-track/dates?from=&to=`(최대 1년 범위, 초과 400): 요약 날짜 + 원본 있는 날짜(KST) 합집합, 정렬.
- `DELETE /my-track?date=`: 그날 내 요약 + 그날 내 원본 삭제(204). `DELETE /my-track`: 내 요약·원본 전부 삭제(204).
- `DELETE /consent`: 공유 끔 → 내 원본·요약·정밀 요청(내가 요청자/대상 모두)·공유 이력(events)·**target=나 인 확인자료**·내 알림함 삭제, `LocationShare` 행 삭제(동의 정보 포함). 상대에게 `location_precise_off` 무음 푸시(정밀 중이었으면). 204.
- 이 엔드포인트들도 `@RequireCouple` 클래스 안에 있으므로 커플이 아니면 403 — **본인 경로·철회는 해제 후에도 가능해야 하므로** 커플 없이 쓰는 경로 처리 필요: `@RequireCouple` 이 메서드 단위로 빠질 수 있는지 확인(`OnboardingGuardInterceptor` 가 AnnotatedElementUtils 로 클래스/메서드 판단). 방법: 본인용 엔드포인트를 별도 컨트롤러 `MyLocationController`(`/api/v1/location/me/...` 아님 — 경로는 위 그대로 유지하려면 같은 prefix 의 다른 컨트롤러, `@RequireCouple` 없이, 스위치 검사 동일)로 분리. 경로 충돌 없게.
- 테스트: 내 경로 조회(요약/원본), 날짜 목록, 날짜 삭제·전체 삭제, 해제 후에도 내 경로 조회 가능, 철회 시 전부 삭제·상대 확인자료(viewer=나)는 남음, 스위치 꺼지면 404.
- 커밋: `feat(api): 내 위치 경로 열람·삭제, 위치 동의 철회`

### Task 4: 웹 — 동의 화면, 약관 페이지, 철회 (웹)

**Files:** `web/src/lib/location.ts`(setSharing 시그니처 확장 + 새 API), `web/src/app/(main)/me/page.tsx`, 새 `web/src/app/terms/location/page.tsx`(공개 페이지, 스위치 꺼지면 notFound), 동의 시트 컴포넌트.

- 공유 토글을 켜면 바로 켜지 않고 **동의 시트**: 약관 요약 + "전문 보기" 링크(`/terms/location`), 체크박스 [필수] 위치기반서비스 이용약관 동의, [필수] 만 14세 이상, [선택] 제공 내역 30일마다 모아서 받기(기본 해제, 설명: 끄면 볼 때마다 알림). 필수 둘 다 체크해야 "켜기". 앱이면 알림 권한이 꺼져 있을 때 "제공 알림을 받으려면 알림을 켜 주세요" 안내 + 알림 설정 버튼(기존 push 브리지).
- 위치 카드에 "위치 동의 철회" 버튼 → 확인 다이얼로그("내 위치 기록이 모두 삭제돼요. 되돌릴 수 없어요") → `DELETE /location/consent`.
- 약관 페이지: `ourtoday-legal/02` 본문을 그대로 옮김(사업자 정보 placeholder 유지 — 스위치로 숨겨져 있음).
- lint 0, build 통과.
- 커밋: `feat(web): 위치 공유 동의 화면·약관 페이지·동의 철회`

### Task 5: 웹 — 내 지난 경로, 알림함 (웹)

**Files:** 새 `web/src/app/(main)/location/history/page.tsx`(스위치 레이아웃 아래라 자동 숨김), `web/src/app/(main)/location/page.tsx`(진입 링크·알림함), `lib/location.ts`.

- 지난 경로: 날짜 목록(`/my-track/dates`, 최근 1년) → 날짜 선택 → 카카오맵에 내 경로 표시(기존 kakaoMap 패턴) → "이 날 경로 지우기" / "내 경로 전부 지우기"(확인 다이얼로그).
- 알림함: `/location` 화면에 "위치 제공 알림" 섹션(최근 통보 목록). 마이페이지 위치 카드에서 "내 지난 경로" 링크.
- 커플이 아니어도(해제 후) 지난 경로 화면은 열려야 함 — `/location` 레이아웃·가드가 커플 필수인지 확인하고, 필요하면 history 만 예외.
- lint 0, build 통과.
- 커밋: `feat(web): 내 지난 위치 경로 보기·지우기, 위치 제공 알림함`

## Review Focus

1. 켤 때 동의 없이는 절대 켜지지 않음(서버 강제). 끌 때는 동의 없이 가능.
2. 확인자료: 실제로 좌표·경로가 나간 경우만, 10분 중복 제거가 제공 누락을 만들지 않는지(새 viewer/kind 는 기록), 정밀 기존 동작 유지.
3. 통보 문구에 좌표·장소 없음. 30일 경계·0건·공유 끈 사용자 처리. 푸시 실패해도 알림함 저장.
4. 철회가 "내 것"만 지우고 상대 데이터(상대가 대상인 확인자료 등)는 안 건드림. 해제 후 본인 기능 접근(커플 가드) 처리.
5. 스위치 꺼지면 새 API 전부 404, 새 웹 화면 전부 숨김. AccessKind 값 추가 없음.
