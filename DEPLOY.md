# 배포 가이드 (Oracle Cloud 상시 무료 + Vercel 프록시)

> 2026-10-25 AWS → Oracle Cloud 이관. 비용 0원 구성.
> `https://ourtoday.vercel.app` (Vercel, HTTPS) → Oracle VM Caddy `:443` (HTTPS, 2026-12 전환) → Spring `:8080` (Spring + Postgres, Docker Compose)

## 현재 인프라

| 항목 | 값 |
|------|-----|
| Oracle 계정 | 개인 테넌시 / 홈 리전 Japan Central (Osaka, `ap-osaka-1`) — 계정 정보는 `DEPLOY.private.md`(git 제외) |
| VM | `ourtoday-api` / VM.Standard.E2.1.Micro (AMD, 1GB + swap 2GB) / Ubuntu 24.04 / 부트 50GB |
| 공인 IP | `$SERVER_IP` — 실제 값은 `DEPLOY.private.md` (임시 공인 IP — 인스턴스 종료 시 바뀜, 재부팅은 유지) |
| 네트워크 | `ourtoday-vcn` / `ourtoday-subnet` / 기본 보안 목록: 22 = 개발자 IP /32, 80·443 = 전체 (8080 은 HTTPS 전환 후 닫음) |
| SSH | `ssh -i ~/.ssh/ourtoday-key ubuntu@$SERVER_IP` |
| 앱 경로 | `/home/ubuntu/ourtoday` (`.env` 는 서버에만) |
| GitHub | `topeanut/ourtoday` (2026-11-22 조직 저장소 `BuildUp2026/build-up-be` 에서 이관), 이미지 `ghcr.io/topeanut/ourtoday-api` |
| Vercel | CLI 사용자 topeanut, 프로젝트 `topeanuts-projects/ourtoday` |
| 카카오 | 앱 `오늘의 우리` (ID 1467289), Redirect URI `https://ourtoday.vercel.app/login/oauth2/code/kakao` |

> 무료 ARM(A1) 서버는 오사카 재고 부족("Out of host capacity")으로 못 만들었음. 여유 생기면 A1 로 옮기면 사양↑ + 서버 빌드 가능.

## 자동화 (2026-10-25~)

| 무엇 | 어떻게 | 확인 |
|------|--------|------|
| **자동 배포** | `main` 에 `api/**` push → GitHub Actions(`.github/workflows/deploy.yml`) 가 test·bootJar 후 `ghcr.io/topeanut/ourtoday-api:latest` 푸시 → 서버 타이머 `ourtoday-deploy-pull`(2분) 가 새 이미지면 교체 | `journalctl -u ourtoday-deploy-pull -n 20` |
| **DB 백업** | 타이머 `ourtoday-backup` 매일 04:00 KST → 서버 `~/backups`(7일) + Object Storage `ourtoday-backup/db/`(30일) | `journalctl -u ourtoday-backup -n 5` |
| **ARM 재시도** | 타이머 `ourtoday-arm-retry` 30분마다(12-13 10분→30분, 1/8코어 CPU 부담) 무료 A1(1코어/6GB — 작게 요청할수록 잘 잡힘) `ourtoday-arm` 생성 시도, 성공 시 `~/ARM_CREATED` 기록 후 타이머 자동 해제 → 이관은 수동 | `journalctl -u ourtoday-arm-retry -n 5`, `cat ~/ARM_CREATED` |

- 서버는 인스턴스 프린시펄(동적 그룹 `ourtoday-vm` + 정책 `ourtoday-vm-policy`)로 OCI API 호출 — 키 파일 없음
- GHCR 읽기 토큰(classic PAT, `read:packages`)으로 서버 `docker login` 되어 있음. **토큰 만료 시 자동 배포만 멈춤** → 새 토큰으로 다시 로그인
- 서버 `.env` 의 `COMPOSE_FILE=docker-compose.prod.yml:docker-compose.image.yml` 때문에 서버에서 `docker compose ...` 는 GHCR 이미지 기준으로 동작
- 타이머 재설치: `bash ~/ourtoday/ops/install-timers.sh`

## 수동 재배포 (자동 배포가 안 될 때, 저사양 서버라 jar 는 로컬에서 빌드)

```bash
# 로컬 (프로젝트 루트)
(cd api && ./gradlew bootJar)                       # → api/build/libs/app.jar
rsync -az --delete -e "ssh -i ~/.ssh/ourtoday-key" \
  --exclude build --exclude .gradle --exclude .idea --exclude bin \
  api docker-compose.prod.yml .env.example ubuntu@$SERVER_IP:~/ourtoday/
rsync -az -e "ssh -i ~/.ssh/ourtoday-key" api/build/libs/app.jar \
  ubuntu@$SERVER_IP:~/ourtoday/api/build/libs/app.jar
ssh -i ~/.ssh/ourtoday-key ubuntu@$SERVER_IP \
  'cd ~/ourtoday && docker compose -f docker-compose.prod.yml up -d --build'
curl https://ourtoday.vercel.app/api/v1/health      # 기동 ~1분
```

서버 `.env` 에 `API_DOCKERFILE=Dockerfile.runtime` 이 있어서 `api/Dockerfile.runtime`(jar 만 복사)로 빌드됨.

## SSH 접속 — Tailscale (2026-12-25~)

서버와 개발 맥이 Tailscale 사설망에 들어가 있어서, 어디서 작업하든 공인 IP·보안 목록과 상관없이 `ssh ourtoday` 로 접속 (맥 `~/.ssh/config` 별칭, 실제 Tailscale 주소는 `DEPLOY.private.md`).

- 새 맥/다른 장소: Tailscale 앱 설치(`brew install --cask tailscale-app`) → 같은 계정 로그인 → `~/.ssh/config` 에 `Host ourtoday` (HostName = 서버 Tailscale 주소, User ubuntu, IdentityFile ~/.ssh/ourtoday-key) 추가. known_hosts 는 공인 IP 항목의 키를 Tailscale 주소로 복사 (`ssh-keygen -F <공인IP>`)
- 서버 쪽: `tailscale status` / `systemctl status tailscaled` (메모리 ~35MB, 부팅 시 자동 시작)
- **서버 노드 키 만료(기본 180일) 끄기**: Tailscale 관리 콘솔 → Machines → `ourtoday-api` → Disable key expiry. 안 끄면 만료되는 날 Tailscale 접속이 끊김
- Tailscale 이 안 될 때만 아래 비상 절차(보안 목록 22번)를 씀

## SSH 가 타임아웃 나면 (비상용 — Tailscale 이 안 될 때)

개발자 공인 IP 가 바뀐 것 (맥에서 `curl -s https://api.ipify.org` 로 확인). **맥 터미널이 아니라** Oracle 콘솔 → Cloud Shell 에서 보안 목록 22번 source 를 새 IP `/32` 로 교체.

`update --force` 는 수신 규칙 **전체를 덮어씀** → 먼저 현재 규칙을 보고, 아래 목록에 없는 규칙이 있으면 같이 넣을 것:

```bash
C=$OCI_TENANCY
VCN=$(oci network vcn list -c $C --display-name ourtoday-vcn --query 'data[0].id' --raw-output)
SL=$(oci network vcn get --vcn-id $VCN --query 'data."default-security-list-id"' --raw-output)

# 1) 현재 규칙 확인 (source / protocol / 포트)
oci network security-list get --security-list-id $SL \
 --query 'data."ingress-security-rules"[].[source,protocol,"tcp-options"."destination-port-range".min]' --output table

# 2) 22번만 새 IP 로 바꾸고 나머지는 유지
oci network security-list update --security-list-id $SL --force --ingress-security-rules \
 '[{"source":"<새IP>/32","protocol":"6","tcpOptions":{"destinationPortRange":{"min":22,"max":22}}},
   {"source":"0.0.0.0/0","protocol":"6","tcpOptions":{"destinationPortRange":{"min":8080,"max":8080}}},
   {"source":"0.0.0.0/0","protocol":"1","icmpOptions":{"type":3,"code":4}},
   {"source":"0.0.0.0/0","protocol":"6","tcpOptions":{"destinationPortRange":{"min":8090,"max":8090}}}]'
```

| 포트 | 용도 |
|---|---|
| 22 | SSH (개발자 IP 만) |
| 80, 443 | Caddy — 운영 API HTTPS (Vercel 이 프록시). 80 은 인증서 발급용 |
| 8080 | 예전 평문 운영 API — **HTTPS 전환 후 삭제** (아래 "서버 구간 HTTPS") |
| 8090 | 같은 서버의 다른 프로젝트 `landings-api` — **빠뜨리면 그 서비스가 끊김** |
| ICMP 3/4 | 경로 MTU 탐색 (지우지 말 것) |
| 8081 | 개발 서버 (`dev.sh up`) — 외부에서 쓸 때만 추가 |

## 서버 구간 HTTPS (Caddy + sslip.io) — 2026-12 보안 점검

예전엔 Vercel → 서버가 `http://IP:8080` 평문이라 토큰·기록·위치가 암호화 없이 인터넷을 지났고, 8080 이 전체 공개라 누구나 API 에 직결할 수 있었음.
도메인이 없어서 `sslip.io`(IP 를 이름으로 바꿔 주는 무료 DNS: `1-2-3-4.sslip.io` → `1.2.3.4`) + Caddy 의 Let's Encrypt 자동 인증서로 해결.
설정 파일: `ops/Caddyfile`, `docker-compose.prod.yml` 의 `caddy` 서비스. **순서대로 하면 끊김 없음** (8080 은 마지막에 닫음).

1. (서버) 80·443 을 이미 쓰는 프로그램이 없는지 확인 — 같은 서버의 `landings-api` 등: `sudo ss -ltnp | grep -E ':(80|443) '` → 결과가 없어야 함
2. (Oracle **Cloud Shell**) 보안 목록에 80·443 수신 규칙 추가 — 위 "SSH 가 타임아웃 나면" 의 `update --force` 목록에 아래 두 줄을 더해서 실행 (기존 규칙 유지):
   `{"source":"0.0.0.0/0","protocol":"6","tcpOptions":{"destinationPortRange":{"min":80,"max":80}}},`
   `{"source":"0.0.0.0/0","protocol":"6","tcpOptions":{"destinationPortRange":{"min":443,"max":443}}}`
3. (서버) `~/ourtoday/.env` 에 `API_HOST=<공인IP의 점을 대시로>.sslip.io` 추가
4. (맥) compose·Caddyfile 복사 후 기동: `rsync -az -e "ssh -i ~/.ssh/ourtoday-key" docker-compose.prod.yml docker-compose.image.yml ubuntu@$SERVER_IP:~/ourtoday/` 와 `rsync -az -e "ssh -i ~/.ssh/ourtoday-key" ops/Caddyfile ubuntu@$SERVER_IP:~/ourtoday/ops/` → 서버에서 `cd ~/ourtoday && docker compose up -d caddy`
5. (맥) 확인: `curl -s https://<API_HOST>/api/v1/health` 가 200 — 처음 몇십 초는 인증서 발급 중. 실패하면 `docker logs ourtoday-caddy`
6. (Vercel) 환경변수 `BACKEND_ORIGIN` 을 `https://<API_HOST>` 로 바꾸고 재배포 → `curl https://ourtoday.vercel.app/api/v1/health` 200, 앱 로그인·글쓰기 확인
7. (Oracle Cloud Shell) 보안 목록에서 **8080 규칙 삭제** (`update --force` 목록에서 8080 줄 빼고 실행) → 외부에서 `curl -m 5 http://<IP>:8080/api/v1/health` 가 타임아웃이어야 함
8. (선택, 이중 잠금) `docker-compose.prod.yml` api `ports` 를 `"127.0.0.1:8080:8080"` 으로 바꿔 복사 후 `docker compose up -d api`

- 인증서는 `caddy_data` 볼륨에 보관·자동 갱신. 볼륨을 지우면 재발급 (Let's Encrypt 주간 발급 한도 주의)
- 공인 IP 가 바뀌면(인스턴스 재생성) `API_HOST` 와 Vercel `BACKEND_ORIGIN` 둘 다 갱신
- Caddy 는 Vercel 이 넘긴 `X-Forwarded-For` 를 그대로 전달(`trusted_proxies`) — API 의 IP 기준 횟수 제한이 실제 사용자 IP 로 동작하게

## 프론트엔드 (Next.js, `web/`) — 2026-10-26~

`https://ourtoday.vercel.app` 는 이제 Next.js 앱. 백엔드 프록시는 `web/next.config.ts` rewrites 가 대신함 (`vercel-proxy/` 는 예전 프록시, 비상용으로만 보관).
배포: `main` 에 `web/**` push → Vercel Git 연동이 자동 배포 (Root Directory `web`, 환경변수 `BACKEND_ORIGIN`). 수동 배포는 `web/README.md`. 서버 `.env` 에 `OAUTH2_SUCCESS_REDIRECT_URI=https://ourtoday.vercel.app/auth/callback` 필요 (비우면 로그인 결과가 JSON 으로 보임).

## 개발 서버 (보류 — 지금은 로컬로 QA)

> 2026-10-26 결정: 서버 메모리가 빠듯해서 개발 서버 대신 **로컬**(`bash ops/local.sh`)로 개발·QA. 아래 구성은 ARM/추가 서버가 생기면 다시 사용

| 항목 | 값 |
|------|-----|
| 주소 | `https://develop-ourtoday.vercel.app` (Vercel 프로젝트 `ourtoday-develop`, 화면 상단 DEV 표시) |
| 백엔드 | 운영 서버의 컨테이너 `ourtoday-api-dev` (포트 8081, JVM 160MB, 컨테이너 320MB) — **필요할 때만 켬** |
| DB | 같은 Postgres 의 `ourtoday_dev` (운영 데이터와 분리), JWT 키도 분리(`DEV_JWT_SECRET`) |
| 로그인 | 카카오 대신 **임시 로그인**(이름만, `POST /api/v1/dev/login`). `dev` 프로필에서만 존재 |
| 배포 | `develop` 브랜치 push → CI 가 `:develop` 이미지 빌드 → `dev.sh up` 때 받음 |

```bash
ssh -i ~/.ssh/ourtoday-key ubuntu@$SERVER_IP 'bash ~/ourtoday/ops/dev.sh up'     # 켜기 (1~2분 뒤 사용)
ssh -i ~/.ssh/ourtoday-key ubuntu@$SERVER_IP 'bash ~/ourtoday/ops/dev.sh down'   # 끄기
```

- 켜 두면 운영도 메모리가 빠듯해짐 → QA 끝나면 끄기
- Oracle 보안 목록에 8081 수신 규칙 필요 (Docker 포트라 서버 iptables 는 무관)
- 프론트 배포: `web/` 를 복사본에서 `npx vercel deploy --prod --yes --build-env NEXT_PUBLIC_DEV=1 --build-env BACKEND_ORIGIN=http://$SERVER_IP:8081` (복사본 이름 `ourtoday-develop`)

## 모바일 앱 (`mobile/`)

Android/iOS 웹뷰 껍데기. 빌드·서명·스토어 메모는 `mobile/README.md`.

## DB 스키마 수동 변경 기록

`ddl-auto: update` 는 enum 체크 제약을 고치지 않음 → enum 값을 추가하면 운영 DB 제약을 직접 바꿔야 함.
- 2026-10-26 `couples.status` 에 `BROKEN` 추가 (커플 해제):
  `alter table couples drop constraint couples_status_check; alter table couples add constraint couples_status_check check (status in ('PENDING','CONNECTED','BROKEN'));`

## Vercel 프록시 재배포 (예전 방식, 비상용)

서버 IP 가 바뀌면 `vercel-proxy/vercel.json` 수정 후 배포.
⚠️ git 저장소 안에서 배포하면 커밋 작성자 권한 문제로 `Blocked` → **git 밖 복사본에서 배포**:

```bash
rm -rf /tmp/ourtoday-proxy && cp -R vercel-proxy /tmp/ourtoday-proxy
npx vercel deploy --cwd /tmp/ourtoday-proxy --prod --yes
```

## 환경변수 (`.env`)

`.env.example` 참고. `DB_PASSWORD`, `JWT_SECRET` 은 서버에서 `openssl rand` 로 생성.
`KAKAO_CLIENT_ID` / `KAKAO_CLIENT_SECRET` = 카카오 앱 1467289 의 REST API 키 / 카카오 로그인 클라이언트 시크릿 (사용자가 직접 입력).
수정 후 `docker compose -f docker-compose.prod.yml up -d`.

## 사진 저장소 (Oracle Object Storage, S3 호환)

| 항목 | 값 |
|------|-----|
| 버킷 | `ourtoday-images` (비공개, 앱이 발급한 임시 URL 로만 접근: 업로드 10분 / 조회 1시간) |
| endpoint | `https://OBJECT_STORAGE_NAMESPACE.compat.objectstorage.ap-osaka-1.oraclecloud.com` (path-style) |
| `.env` | `STORAGE_ENDPOINT`, `STORAGE_REGION=ap-osaka-1`, `STORAGE_BUCKET`, `STORAGE_ACCESS_KEY`/`STORAGE_SECRET_KEY` |
| 키 | Oracle 콘솔 > 내 프로필 > 고객 암호 키(Customer Secret Keys) — 사용자가 서버에서 직접 입력 |

- endpoint·키 중 하나라도 비면 앱은 정상 기동하고 **이미지 API 만 비활성** (2026-10-26 키 없이 endpoint 만 넣어 502 났던 사고 대응)
- 점검: `bash ~/ourtoday/ops/e2e-image.sh` — 임시 유저·커플로 업로드 URL → PUT → 게시글 첨부 → 다운로드 → 삭제까지 확인 후 임시 데이터 정리
- 자동 배포는 **이미지만** 바꿈. `docker-compose*.yml`·`ops/` 변경은 서버로 직접 복사(`rsync`) 후 `docker compose up -d`
- 자동 배포(`ops/deploy-pull.sh`)는 교체 후 `/api/v1/health` 를 최대 8분(`HEALTH_TIMEOUT`) 기다리고, 통과 못 하면 **이전 이미지로 되돌림**. 실패한 이미지 ID 는 서버 `~/ourtoday/.deploy-bad-image` 에 남고 같은 이미지는 다시 올리지 않음(고친 이미지를 push 하면 다시 시도). 이전 이미지는 통과 후에만 정리. 로그: `journalctl -u ourtoday-deploy-pull`

## 위치 데이터 암호화 키

- 위치 좌표·일자 경로·기록 장소는 DB 에 AES-256-GCM 암호문으로 저장(`LocationCrypto`)
- `.env` 의 `LOCATION_ENCRYPTION_KEY`(base64 32바이트, 선택)가 있으면 그 키로 잠그고, 없으면 `JWT_SECRET` 에서 파생한 키 사용 (현재 운영은 파생 키)
- **`JWT_SECRET` 을 바꾸면 파생 키로 잠근 데이터를 풀 수 없음** → 바꾸기 전에 `LOCATION_ENCRYPTION_KEY` 를 먼저 넣고 재암호화 작업을 거칠 것
- 시작 시 `LocationEncryptionMigrator` 가 평문 데이터를 암호화로 옮김(멱등, 실패해도 서버 기동은 계속). 이 배포 이후 예전 API 버전으로 되돌리면 장소가 안 보임(데이터는 암호문 컬럼에 그대로 있음)

## DB 백업 / 복원

```bash
# 백업 (로컬로)
ssh -i ~/.ssh/ourtoday-key ubuntu@$SERVER_IP \
  'docker exec ourtoday-postgres pg_dump -U ourtoday -d ourtoday --no-owner --clean --if-exists | gzip' \
  > ~/ourtoday-backup/ourtoday_$(date +%Y%m%d_%H%M).sql.gz
# 복원
gunzip -c <백업파일> | ssh -i ~/.ssh/ourtoday-key ubuntu@$SERVER_IP \
  'docker exec -i ourtoday-postgres psql -U ourtoday -d ourtoday -q'
```

## 비용 메모

- Oracle 상시 무료(AMD Micro VM, 부트 볼륨 50GB/200GB, 네트워크). **유료 업그레이드만 안 하면 청구 없음.** 30일 체험 크레딧이 끝나도 상시 무료 자원은 유지.
- Vercel Hobby, 카카오 무료. AWS 는 2026-10-25 전부 삭제.
- 놀고 있는 무료 VM 은 Oracle 이 회수할 수 있음 → 정기 백업 권장.

## 푸시 알림 (Firebase)

- Firebase 프로젝트: `ourtoday-15d98` (FCM). 앱 설정 파일은 각 앱 프로젝트에 포함.
- 서버 환경변수 `FIREBASE_SERVICE_ACCOUNT` = 서비스 계정 JSON 의 **base64**. 발급: Firebase 콘솔 › 프로젝트 설정 › 서비스 계정 › 새 비공개 키. 비어 있으면 푸시 비활성(Noop sender, 서버는 정상 기동).
- 설정 순서 (값은 사용자가 서버에서 직접 입력, 저장소에 커밋 금지):
  1. `docker-compose.prod.yml` 의 api `environment:` 에 `FIREBASE_SERVICE_ACCOUNT` 가 들어 있어야 컨테이너가 값을 받음. 자동 배포는 이미지만 바꾸므로 **이 compose 파일을 서버로 직접 복사**:
     `rsync -az -e "ssh -i ~/.ssh/ourtoday-key" docker-compose.prod.yml docker-compose.image.yml ubuntu@$SERVER_IP:~/ourtoday/`
  2. Oracle VM 의 `~/ourtoday/.env` 에 `FIREBASE_SERVICE_ACCOUNT=<base64>` 추가
  3. `cd ~/ourtoday && docker compose up -d` 로 재기동 (서버는 `.env` 의 COMPOSE_FILE 사용)
  4. 확인: `docker logs ourtoday-api 2>&1 | grep -E "푸시 발송 비활성"` 결과가 **없어야** 함. `미설정 → 푸시 발송 비활성` 이 보이면 compose/.env 가 컨테이너에 안 들어간 것, `읽지 못함(...) → 푸시 발송 비활성` 이면 base64·JSON 값이 깨진 것 (둘 다 서버는 정상 기동하고 푸시만 꺼짐)
- iOS: APNs 인증 키 ID `APNS_KEY_ID` 를 Firebase 에 업로드(개발+운영). .p8 파일은 `~/.secrets/ourtoday/` 에만 보관, 커밋 금지.
- 작년 오늘 알림: 서버 cron 매일 20:00 KST.
- 앱 버전: Android 1.1.0 (versionCode 2), iOS 1.0.2 (빌드 3).
