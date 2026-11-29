#!/usr/bin/env bash
# 서버에서 2분마다 실행 (systemd timer). GHCR 의 latest 이미지가 바뀌었을 때만 api 컨테이너 교체
#
# 교체 후 헬스체크(/api/v1/health)가 제한 시간 안에 통과하지 않으면 이전 이미지로 되돌린다.
# 실패한 이미지 ID 는 .deploy-bad-image 에 적어 두고, 같은 이미지는 다시 올리지 않는다 (새 이미지가 push 되면 다시 시도).
# 이전 이미지는 헬스체크가 통과한 뒤에만 정리(prune) — 그 전에 지우면 되돌릴 이미지가 없다.
# compose 오버라이드에 pull_policy: always 가 있어 up 이 다시 pull 하지 않도록 --pull never 로 띄운다.
set -euo pipefail
cd /home/ubuntu/ourtoday

# 헬스체크 대기(최대 몇 분) 중에 다음 타이머가 겹쳐 돌지 않게
exec 9>/tmp/ourtoday-deploy.lock
flock -n 9 || exit 0

IMAGE=ghcr.io/topeanut/ourtoday-api:latest
COMPOSE="docker compose -f docker-compose.prod.yml -f docker-compose.image.yml"
HEALTH_URL=http://127.0.0.1:8080/api/v1/health
HEALTH_TIMEOUT=${HEALTH_TIMEOUT:-480}   # 1GB VM 은 기동에 3분 남짓 걸림
BAD_FILE=.deploy-bad-image

before=$(docker image inspect --format '{{.Id}}' "$IMAGE" 2>/dev/null || true)
$COMPOSE pull -q api
after=$(docker image inspect --format '{{.Id}}' "$IMAGE")

if [ "$before" = "$after" ]; then
  exit 0
fi

if [ -f "$BAD_FILE" ] && [ "$(cat "$BAD_FILE")" = "$after" ]; then
  # 이미 헬스체크에 실패했던 이미지 — 태그만 되돌리고 지금 돌고 있는 이전 버전 유지
  [ -n "$before" ] && docker tag "$before" "$IMAGE"
  exit 0
fi

echo "$(date -Is) 새 이미지 → api 교체"
$COMPOSE up -d --pull never api

deadline=$((SECONDS + HEALTH_TIMEOUT))
until curl -fsS -m 5 "$HEALTH_URL" >/dev/null 2>&1; do
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "$(date -Is) 헬스체크 실패(${HEALTH_TIMEOUT}초) → 이전 이미지로 되돌림"
    echo "$after" > "$BAD_FILE"
    if [ -n "$before" ]; then
      docker tag "$before" "$IMAGE"
      $COMPOSE up -d --pull never api
    fi
    exit 1
  fi
  sleep 10
done

echo "$(date -Is) 교체 완료 (헬스체크 통과)"
rm -f "$BAD_FILE"
docker image prune -f >/dev/null
