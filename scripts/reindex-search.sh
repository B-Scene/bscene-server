#!/usr/bin/env bash
# 배포 직후 spring 컨테이너의 정상 기동을 확인하고 ES 전체 재색인을 호출한다 (#424)
#
# 순서
#   1. 컨테이너가 healthy(readiness UP)가 될 때까지 대기 — 재시작·종료가 감지되면 즉시 실패
#      readiness는 DB·Redis·ES 상태를 보지 않으므로 ES 장애는 3단계(종료 코드 5)에서 드러남
#   2. 현재 기동분 로그에 부트 완료 줄("Started BsceneApplication in ...")이 있는지 확인
#      (이미지·설정이 같아 컨테이너가 재생성되지 않은 재배포면 로그가 로테이션됐을 수 있어 생략)
#   3. 컨테이너 안에서 POST /api/internal/search/reindex 호출 — 실패하면 약 15초 동안 재시도
#
# 사용 : 서버에서 bash scripts/reindex-search.sh (CD가 compose 재기동 직후 호출)
#
# 종료 코드
#   0 성공
#   1 실행 환경·설정 오류 (docker 없음, 컨테이너 없음, 잘못된 설정값)
#   2 healthy 대기 시간 초과
#   3 재시작·종료 감지 (크래시 루프 의심)
#   4 healthy지만 부트 완료 로그 없음 (메인 클래스명 변경 등)
#   5 재색인 호출 실패
#
# 설정 (환경변수로 덮어쓰기)
#   SPRING_CONTAINER        대상 컨테이너 이름                       기본 spring
#   HEALTH_TIMEOUT          healthy·부트 완료 대기 최대 시간(초)     기본 240
#   HEALTH_POLL_INTERVAL    상태 확인 간격(초)                       기본 5
#   HEALTH_URL              healthcheck 없는 컨테이너용 직접 확인 주소 기본 http://localhost:8081/actuator/health/readiness
#   BOOT_LOG_PATTERN        부트 완료 로그 정규식(ERE)               기본 Started BsceneApplication in
#   FRESH_START_WINDOW      이번 배포에서 기동됐다고 보는 범위(초)   기본 300
#   REINDEX_URL             재색인 주소 (컨테이너 안 기준)           기본 http://localhost:8080/api/internal/search/reindex
#   REINDEX_RETRY_WINDOW    첫 실패 후 재시도하는 시간(초)           기본 15
#   REINDEX_RETRY_INTERVAL  재시도 간격(초)                          기본 3
#   REINDEX_MAX_TIME        재색인 호출 1회 최대 시간(초)            기본 120
#
# 레포가 공개라 Actions 로그도 공개 — 컨테이너 로그 원문은 출력하지 않는다

set -euo pipefail

SPRING_CONTAINER="${SPRING_CONTAINER:-spring}"
HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-240}"
HEALTH_POLL_INTERVAL="${HEALTH_POLL_INTERVAL:-5}"
HEALTH_URL="${HEALTH_URL:-http://localhost:8081/actuator/health/readiness}"
BOOT_LOG_PATTERN="${BOOT_LOG_PATTERN:-Started BsceneApplication in }"
FRESH_START_WINDOW="${FRESH_START_WINDOW:-300}"
REINDEX_URL="${REINDEX_URL:-http://localhost:8080/api/internal/search/reindex}"
REINDEX_RETRY_WINDOW="${REINDEX_RETRY_WINDOW:-15}"
REINDEX_RETRY_INTERVAL="${REINDEX_RETRY_INTERVAL:-3}"
REINDEX_MAX_TIME="${REINDEX_MAX_TIME:-120}"

log() { printf '[reindex-search] %s %s\n' "$(date '+%H:%M:%S')" "$*"; }
fail() {
  local code=$1
  shift
  printf '[reindex-search] %s ERROR %s\n' "$(date '+%H:%M:%S')" "$*" >&2
  if ((code >= 2)); then
    printf '[reindex-search] 서버에서 확인 : docker logs --tail 200 %s\n' "$SPRING_CONTAINER" >&2
  fi
  exit "$code"
}

require_positive_int() {
  local name=$1 value=$2
  [[ $value =~ ^[1-9][0-9]*$ ]] || fail 1 "$name 는 1 이상의 정수여야 합니다 (현재: '$value')"
}

require_positive_int HEALTH_TIMEOUT "$HEALTH_TIMEOUT"
require_positive_int HEALTH_POLL_INTERVAL "$HEALTH_POLL_INTERVAL"
require_positive_int FRESH_START_WINDOW "$FRESH_START_WINDOW"
require_positive_int REINDEX_RETRY_WINDOW "$REINDEX_RETRY_WINDOW"
require_positive_int REINDEX_RETRY_INTERVAL "$REINDEX_RETRY_INTERVAL"
require_positive_int REINDEX_MAX_TIME "$REINDEX_MAX_TIME"

# docker StartedAt(UTC, RFC3339Nano) → epoch 초. GNU date(서버) 우선, BSD date(macOS) 대안, 실패 시 빈 값
to_epoch() {
  local ts=${1%%.*}
  ts=${ts%Z}
  date -u -d "$ts" +%s 2>/dev/null || date -j -u -f '%Y-%m-%dT%H:%M:%S' "$ts" +%s 2>/dev/null || true
}

command -v docker >/dev/null 2>&1 || fail 1 "docker 명령을 찾을 수 없습니다"
docker inspect "$SPRING_CONTAINER" >/dev/null 2>&1 || fail 1 "컨테이너 '$SPRING_CONTAINER' 가 없습니다"

# ===== 1·2. healthy + 부트 완료 로그 대기 =====
# compose up 직후의 재시작 횟수를 기준으로 삼는다 (이미지가 같아 재생성되지 않았으면 0이 아닐 수 있음)
baseline_restarts=$(docker inspect --format '{{.RestartCount}}' "$SPRING_CONTAINER")
log "'$SPRING_CONTAINER' 기동 확인 시작 (최대 ${HEALTH_TIMEOUT}초, 기준 재시작 횟수 ${baseline_restarts})"

start=$SECONDS
script_start_epoch=$(date +%s)
last_state=""
while true; do
  info=$(docker inspect --format \
    '{{.State.Status}}|{{.State.Restarting}}|{{.RestartCount}}|{{.State.StartedAt}}|{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' \
    "$SPRING_CONTAINER") || fail 1 "컨테이너 상태 조회 실패"
  IFS='|' read -r status restarting restarts started_at health <<<"$info"

  if [[ $restarting == "true" ]] || ((restarts > baseline_restarts)); then
    fail 3 "재시작 감지 (status=${status}, 재시작 횟수 ${baseline_restarts} → ${restarts}) — 크래시 루프 의심"
  fi
  if [[ $status == "exited" || $status == "dead" ]]; then
    fail 3 "컨테이너가 종료됨 (status=${status})"
  fi

  # compose healthcheck가 없는 환경(서버별 compose)이면 actuator readiness를 직접 확인
  if [[ $health == "none" && $status == "running" ]]; then
    if docker exec "$SPRING_CONTAINER" curl -fsS -o /dev/null --max-time 4 "$HEALTH_URL" >/dev/null 2>&1; then
      health="healthy(직접 확인)"
    else
      health="starting(직접 확인)"
    fi
  fi

  if [[ $health == healthy* ]]; then
    # compose가 컨테이너를 재생성하지 않은 재배포(같은 이미지·설정)면 부트 로그가 이미 로테이션됐을 수 있다
    started_epoch=$(to_epoch "$started_at")
    if [[ -n $started_epoch ]] && ((started_epoch < script_start_epoch - FRESH_START_WINDOW)); then
      log "기동 확인 완료 (${health}, 이번 배포에서 재생성되지 않은 컨테이너 — StartedAt ${started_at}, 부트 로그 확인 생략)"
      break
    fi
    # 현재 기동분(StartedAt 이후) 로그만 본다 — grep -q는 SIGPIPE로 pipefail에 걸릴 수 있어 -c 사용
    boot_lines=$(docker logs --since "$started_at" "$SPRING_CONTAINER" 2>&1 | grep -Ec "$BOOT_LOG_PATTERN" || true)
    if ((boot_lines > 0)); then
      log "기동 확인 완료 (${health}, 부트 완료 로그 확인, $((SECONDS - start))초 경과)"
      break
    fi
    health="${health}, 부트 완료 로그 대기"
  fi

  state="status=${status}, health=${health}"
  if [[ $state != "$last_state" ]]; then
    log "대기 중 : ${state} ($((SECONDS - start))초 경과)"
    last_state=$state
  fi

  if ((SECONDS - start >= HEALTH_TIMEOUT)); then
    if [[ $health == healthy* ]]; then
      fail 4 "healthy지만 ${HEALTH_TIMEOUT}초 안에 부트 완료 로그('${BOOT_LOG_PATTERN}')를 찾지 못함"
    fi
    fail 2 "${HEALTH_TIMEOUT}초 안에 healthy를 확인하지 못함 (${state})"
  fi
  sleep "$HEALTH_POLL_INTERVAL"
done

# ===== 3. 재색인 호출 =====
# 8080은 호스트에 공개되지 않으므로 컨테이너 안에서 호출한다 (nginx는 /api/internal 외부 접근 차단)
attempt=0
retry_deadline=""
while true; do
  attempt=$((attempt + 1))
  log "재색인 호출 (${attempt}회차, 최대 ${REINDEX_MAX_TIME}초)"

  if body=$(docker exec "$SPRING_CONTAINER" curl -fsS -X POST --max-time "$REINDEX_MAX_TIME" "$REINDEX_URL" 2>&1); then
    log "재색인 성공 (응답 본문은 공개 로그라 출력하지 않음)"
    exit 0
  else
    rc=$?
  fi

  # curl 시간 초과(28)는 서버에서 재색인이 아직 진행 중일 수 있다
  # 다시 호출하면 인덱스 삭제·재생성이 겹치므로 재시도하지 않는다
  if ((rc == 28)); then
    fail 5 "재색인 호출이 ${REINDEX_MAX_TIME}초 안에 끝나지 않음 — 서버 로그의 '검색 전체 재색인 완료' 여부를 확인하세요"
  fi

  if [[ -z $retry_deadline ]]; then
    retry_deadline=$((SECONDS + REINDEX_RETRY_WINDOW))
  fi
  if ((SECONDS + REINDEX_RETRY_INTERVAL > retry_deadline)); then
    fail 5 "재색인 실패 — ${REINDEX_RETRY_WINDOW}초 동안 ${attempt}회 시도 (마지막 종료 코드 ${rc} : ${body}) — ES·DB 연결 상태를 확인하세요"
  fi
  log "재색인 실패 (종료 코드 ${rc} : ${body}) — ${REINDEX_RETRY_INTERVAL}초 후 재시도"
  sleep "$REINDEX_RETRY_INTERVAL"
done
