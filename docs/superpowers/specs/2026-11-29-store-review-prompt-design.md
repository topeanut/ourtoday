# 스토어 리뷰 요청 (인앱 리뷰 팝업) — 설계

## 왜
스토어 후기가 쌓여야 처음 보는 사람이 믿고 설치한다. 지금은 앱 안에서 리뷰를 부탁하는 장치가 없다.

## 목표 / 비목표 / 안티 목표
- 목표: 사용자가 가장 기분 좋은 순간에 **공식 인앱 리뷰 팝업**(Android Play In-App Review, iOS `SKStoreReviewController`)을 띄운다.
- 비목표: 리뷰 작성 여부 추적, 통계, 서버 저장.
- 안티 목표: 커스텀 "만족하세요?" 모달로 긍정 응답자만 스토어로 보내기(리뷰 게이팅, 양 스토어 정책 위반). 글 쓰는 흐름을 끊는 타이밍.

## 트리거 (사용자 선택: A)
게시글 상세에서 **내가 쓴 글에 상대(작성자가 나 아님)의 댓글이 보일 때**, 아래 조건을 모두 만족하면 1회 요청.
- 새 버전 앱 안 (UA `OurTodayApp/1.1` 이상). 웹 브라우저·구버전 앱은 무시
- 이 기기에서 처음 쓴 날로부터 7일 이상
- 마지막 요청 후 120일 이상 (요청한 적 없으면 통과)
- 댓글 목록을 불러온 뒤 약 1.5초 지연 후 호출 (화면 진입 직후 튀지 않게)

## 접근 방식
| 방식 | 장점 | 단점 | 결정 |
|------|------|------|------|
| 1. 웹 localStorage 저장 | 서버·DB 변경 없음, 조건을 웹 배포만으로 조정 | 재설치 시 기록 초기화 (OS 횟수 제한이 있어 영향 작음) | **선택** |
| 2. 서버 `users.review_prompted_at` | 기기 간 유지, 정확한 가입일·글 수 조건 | 마이그레이션·API·테스트 추가, 이득 작음 | 제외 |
| 커스텀 별점 모달 → 스토어 이동 | 결과 파악 가능 | 리뷰 게이팅 정책 위반 | 제외 |

## 구성
- **웹** `web/src/lib/review.ts`(신규): `maybeRequestReview()` — 조건 검사, localStorage 키 `ourtoday.review.firstSeen` / `ourtoday.review.lastAsked`, `postNative({ type: "requestReview" })`. 첫 방문 기록은 앱 실행 시(세션 로드 시점) 남긴다.
- **웹** `CommentSection`: 댓글 로드 후 "글 작성자 = 나 && 상대 댓글 존재"이면 `maybeRequestReview()` 호출. 글 작성자 id 를 prop 으로 받는다.
- **Android**: `com.google.android.play:review-ktx` 추가, `NativeBridge` 에 `requestReview` 처리 (`ReviewManager.requestReviewFlow` → `launchReviewFlow`, 실패는 무시). UA `OurTodayApp/1.1`, `versionName` 1.2.0.
- **iOS**: 브리지에 `requestReview` → `SKStoreReviewController.requestReview(in: windowScene)`. UA `OurTodayApp/1.1`, `MARKETING_VERSION` 올림.
- **문서**: `mobile/README.md` 브리지 표에 `requestReview` 추가.

## 빌더에게 남긴 것 (내 판단)
- 7일·120일·1.5초 수치는 조정 가능한 상수로.
- UA 버전 비교는 `OurTodayApp/(\d+)\.(\d+)` 파싱.
- 테스트: 내부 테스트 트랙(Android `FakeReviewManager` 또는 내부 앱 공유)에서 팝업 확인. iOS 는 개발 빌드에서 항상 표시, TestFlight 에선 표시 안 됨.
