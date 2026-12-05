# 오늘의 우리 (OurToday)

연인이 **세 줄 일기와 사진**으로 관계를 기록하는 커플 기록 서비스입니다.
길게 쓰지 않아도, 매일 쓰지 않아도 쌓일수록 가치가 커지는 기록을 목표로 합니다.

- 서비스: <https://ourtoday-app.vercel.app> (웹으로 바로 시작, Android 출시 준비 중)
- 역할: 기획, 백엔드 설계와 구현, 배포와 운영 (1인 개발)
- 기간: 2026.05 ~ 운영 중

## 주요 기능

- 카카오 로그인, 초대 코드로 커플 연결
- 세 줄 일기와 사진 4장 기록, 댓글과 반응
- 공유 캘린더, 버킷리스트, 작년 오늘 다시 보기
- 상대의 기록과 반응을 알려 주는 푸시 알림
- 데이터 내보내기(zip), 커플 해제와 회원 탈퇴

## 기술 스택

| 영역 | 사용 기술 |
| --- | --- |
| API 서버 | Java 21, Spring Boot 3.5, Spring Security, OAuth2(카카오), JWT, Spring Data JPA, PostgreSQL |
| 인프라 | Docker Compose, Oracle Cloud 무료 VM, GitHub Actions, GHCR, Cloudflare R2(이미지), FCM |
| 클라이언트 | Next.js 15, React 19 (웹), iOS와 Android 네이티브 WebView 앱 |

## 구조

```text
api/            Spring Boot API 서버 (도메인별 패키지: auth, couple, post, calendar, comment, push, location ...)
web/            Next.js 웹 클라이언트
mobile/         iOS, Android WebView 앱과 네이티브 브리지
landing/        서비스 소개 페이지 (Astro)
vercel-proxy/   HTTPS 도메인에서 API 서버로 요청을 넘기는 프록시
ops/            서버 설정, 자동 배포, DB 백업 스크립트
schema.dbml     ERD
```

## 서버 설계에서 고민한 것

### 1. 인증은 서버가 책임지는 구조

카카오 OAuth2 로그인을 서버에서 처리하고, 클라이언트는 JWT만 받습니다.
Access Token은 30분, Refresh Token은 14일이며 Refresh Token은 HttpOnly 쿠키로 발급합니다.
프로필과 커플 연결이 끝나지 않은 사용자는 `PROFILE_REQUIRED`, `COUPLE_REQUIRED` 가드로 접근을 막고, 모든 실패는 표준 에러 형식으로 응답합니다.

### 2. 관계가 끝나도 남는 데이터 지키기

커플 서비스는 관계가 끝나도 기록이 남습니다.
커플을 해제한 뒤 새 상대에게 이전 관계의 위치 기록이 보이지 않도록 조회 범위를 커플 단위로 제한했고,
해제와 탈퇴 시 양쪽 데이터를 정리합니다.
위치 좌표와 장소처럼 민감한 값은 **AES-256-GCM**으로 암호화해 저장하며, 기존 평문 데이터는 자동으로 옮기고 옮기기에 실패해도 서버 기동은 유지되도록 했습니다.
사진은 비공개 버킷에 저장하고 presigned URL로만 접근합니다.

### 3. 1GB 메모리 서버에서 안정적으로 운영하기

비용을 0원으로 만들기 위해 AWS에서 Oracle Cloud 무료 VM(1GB 메모리)으로 이관했습니다.
작은 메모리에 맞게 JVM 옵션(힙 256MB, SerialGC, C1 컴파일러)을 조정하고 `open-in-view`를 껐습니다.

### 4. 사람이 지켜보지 않아도 되는 배포

`main`에 API 변경이 올라가면 GitHub Actions가 테스트와 빌드를 거쳐 이미지를 GHCR에 올리고, 서버가 새 이미지를 받아 교체합니다.
교체 후 **헬스체크에 실패하면 이전 이미지로 자동으로 되돌리고**, 실패한 이미지는 다시 배포하지 않습니다.
DB는 매일 자동 백업합니다.

### 5. 테스트로 지키는 핵심 로직

기능을 추가할 때 테스트를 함께 작성해 195개의 테스트(JUnit)로 인증, 커플 권한, 위치 공유 이력 경계 등을 검증합니다.
시간에 의존하는 로직은 테스트용 Clock을 주입해 경계 조건을 고정했습니다.

## 문서

- [PLAN.md](./PLAN.md): 기획, MVP 범위와 의도적으로 제외한 기능
- [API.md](./API.md): API 명세
- [API-CONVENTIONS.md](./API-CONVENTIONS.md): API 작성 규칙
- [schema.dbml](./schema.dbml): ERD
- [DEPLOY.md](./DEPLOY.md): 배포와 운영 가이드

## 로컬 실행

```bash
bash ops/local.sh   # PostgreSQL, API 서버, 웹을 한 번에 실행 → http://localhost:3100
```
