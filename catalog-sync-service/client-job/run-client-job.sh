#!/bin/bash
# Job of one client. It runs outside the application, on Linux or in Git Bash on Windows.
#   bash run-client-job.sh zudio        keeps running and does the job at the times of SCHEDULE
#   bash run-client-job.sh zudio now    does the job once, now, and ends
#   bash run-client-job.sh zudio stop   stops the running script
# The settings are read from clients/zudio.conf before every run, so they can change while the script is running.
# Exit code of "now": 0 = all done, 1 = something needs attention (see the log), 2 = wrong settings
HERE="$(cd "$(dirname "$0")" && pwd)"
NAME="$1"
ACTION="$2"
CONF="$HERE/clients/$NAME.conf"
if [ -z "$NAME" ] || [ ! -f "$CONF" ]; then
  echo "Settings file not found: $CONF"
  exit 2
fi
mkdir -p "$HERE/logs"
STOP_FILE="$HERE/logs/$NAME.stop"
TRIGGER_TYPE=SCHEDULED   # saved as trigger_type of the run
get() { sed -n "s/^$1=//p" "$CONF" | tail -n 1 | tr -d '\r'; }
LOG="$HERE/logs/$NAME.log"
LOG_MAX=$(( 5 * 1024 * 1024 ))   # 5 MB, then a new file starts. The last 3 old files are kept: .log.1 is the newest
log() {
  if [ -f "$LOG" ] && [ "$(stat -c %s "$LOG")" -ge "$LOG_MAX" ]; then
    [ ! -f "$LOG.2" ] || mv -f "$LOG.2" "$LOG.3"
    [ ! -f "$LOG.1" ] || mv -f "$LOG.1" "$LOG.2"
    mv -f "$LOG" "$LOG.1"
  fi
  echo "$(date '+%F %T') [$NAME] $*" | tee -a "$LOG"
}
one_line() { printf '%s' "$1" | tr -d '\r' | tr '\n' ' ' | cut -c1-600; }

HELD=()   # the locks of this script
# A lock is a folder. A lock that was not touched for 10 minutes was left by a crash and is removed.
take_lock() {
  [ -z "$(find "$1" -maxdepth 0 -mmin +10 2>/dev/null)" ] || rmdir "$1"
  mkdir "$1" 2>/dev/null && HELD+=("$1")
}
# Waits, keeps the locks fresh and reacts to "stop".
pause() {
  local end=$(( $(date +%s) + $1 )) left
  while left=$(( end - $(date +%s) )); [ "$left" -gt 0 ]; do
    if [ -f "$STOP_FILE" ]; then log "Stop requested"; exit 1; fi
    sleep $(( left < 20 ? left : 20 ))
    [ ${#HELD[@]} -eq 0 ] || touch -c "${HELD[@]}"
  done
}

# Sends one request. Sets STATUS (HTTP status, 000 = no answer) and BODY.
call() {
  local out
  out="$(curl -s --max-time 180 -H "X-API-Key: $KEY" -H "X-Trigger-Type: $TRIGGER_TYPE" -w '\n%{http_code}' "$@")"
  STATUS="${out##*$'\n'}"
  BODY="${out%$'\n'*}"
}
# The same, but tries up to 5 times when the service is busy or does not answer.
call_retry() {
  local i
  for i in 1 2 3 4 5; do
    call "$@"
    case "$STATUS" in
      000|429|502|503|504) ;;
      409) [[ "$BODY" == *RUN_IN_PROGRESS* ]] || return ;;
      *) return ;;
    esac
    if [ "$i" -lt 5 ]; then
      log "Busy or no answer ($STATUS), next try in $RETRY seconds"
      pause "$RETRY"
    fi
  done
}

# The job itself, one time. Always called in a subshell, so "exit" ends only the job.
job() {
  local LOCK="$HERE/logs/$NAME.job.lock" END RESULT=0 COUNT=0 FILE BASE NEW DOWN=""
  URL="$(get API_URL)"; URL="${URL%/}"
  KEY="$(get API_KEY)"
  PARTNER="$(get PARTNER)"
  MODE="$(get MODE)"
  FOLDER="$(get FOLDER)"
  WAIT="$(get WAIT_MINUTES)"; WAIT="${WAIT:-60}"
  CHECK="$(get CHECK_MINUTES)"; CHECK="${CHECK:-5}"
  RETRY="$(get RETRY_SECONDS)"; RETRY="${RETRY:-60}"
  if [ -z "$URL" ] || [ -z "$KEY" ] || [ -z "$PARTNER" ]; then
    log "ERROR: API_URL, API_KEY and PARTNER are needed"
    exit 2
  fi
  if ! [[ "$WAIT$CHECK$RETRY" =~ ^[0-9]+$ ]]; then
    log "ERROR: WAIT_MINUTES, CHECK_MINUTES and RETRY_SECONDS must be whole numbers"
    exit 2
  fi
  case "$MODE" in
    UPLOAD) [ -d "$FOLDER" ] || { log "ERROR: FOLDER not found: $FOLDER"; exit 2; } ;;
    TRIGGER) ;;
    *) log "ERROR: MODE must be UPLOAD or TRIGGER"; exit 2 ;;
  esac
  if ! take_lock "$LOCK"; then
    log "The job is already running, nothing to do"
    exit 0
  fi
  trap 'rmdir "$HERE/logs/$NAME.job.lock" 2>/dev/null' EXIT

  # With several runs a day most checks find nothing: code 3 = no new files, only one line in the log.
  shopt -s nullglob nocaseglob
  if [ -n "$OFTEN" ] && [ "$MODE" = UPLOAD ]; then
    set -- "$FOLDER"/*.csv
    [ $# -gt 0 ] || exit 3
  fi

  # 1. Is the application up? If not, check again every CHECK_MINUTES, for up to WAIT_MINUTES.
  END=$(( $(date +%s) + WAIT * 60 ))
  while [ "$(curl -s -o /dev/null --max-time 10 -w '%{http_code}' "$URL/actuator/health/readiness")" != 200 ]; do
    if [ "$(date +%s)" -ge "$END" ]; then
      log "ERROR: the application is not up after $WAIT minutes, nothing was sent"
      exit 1
    fi
    DOWN=1
    log "The application is not up, next check in $CHECK minutes"
    pause $(( CHECK * 60 ))
  done
  [ -n "$OFTEN" ] && [ -z "$DOWN" ] || log "The application is up"

  # 2a. TRIGGER: the service reads the partner's own source (partner API, S3 or shared folder)
  if [ "$MODE" = TRIGGER ]; then
    call_retry -X POST -H 'Content-Type: application/json' -d "{\"partnerCode\":\"$PARTNER\"}" "$URL/api/v1/runs"
    if [ -n "$OFTEN" ] && [ "$STATUS" = 200 ]; then
      # files that are in the folder but were not taken, with the reason (at most 5)
      printf '%s' "$BODY" | grep -oE '"file" ?: ?"[^"]*", ?"reason" ?: ?"[^"]*"' | head -n 5 \
        | sed -E 's/"file" ?: ?"([^"]*)", ?"reason" ?: ?"([^"]*)"/\1: not loaded. \2/' \
        | while IFS= read -r LINE; do log "$LINE"; done
      exit 3
    fi
    log "Answer $STATUS: $(one_line "$BODY")"
    case "$STATUS" in
      202) log "Started. The service works in the background, the result comes by email"; exit 0 ;;
      200) log "Nothing new to load"; exit 0 ;;
      *)   log "ERROR: not started"; exit 1 ;;
    esac
  fi

  # 2b. UPLOAD: send every CSV file of the folder, in name order. "respond-async": the service answers 202 at once.
  mkdir -p "$FOLDER/done" "$FOLDER/failed"
  for FILE in "$FOLDER"/*.csv; do
    BASE="$(basename "$FILE")"
    NEW="$(date '+%Y%m%d-%H%M%S')_$BASE"
    if [ $(( $(date +%s) - $(stat -c %Y "$FILE") )) -lt 10 ]; then
      log "$BASE: still being copied, left for the next run"
      RESULT=1
      continue
    fi
    [ "$COUNT" -eq 0 ] || pause 5   # the service loads one file per partner at a time
    COUNT=$((COUNT + 1))
    log "$BASE: sending"
    call_retry -H 'Prefer: respond-async' -F "file=@\"$FILE\"" "$URL/api/v1/ingestions/uploads?partnerCode=$PARTNER"
    log "$BASE: answer $STATUS: $(one_line "$BODY")"
    case "$STATUS" in
      202)
        mv "$FILE" "$FOLDER/done/$NEW"
        log "$BASE: received. The service works in the background, the result comes by email" ;;
      200)
        mv "$FILE" "$FOLDER/done/$NEW"
        log "$BASE: accepted" ;;
      400|422)
        mv "$FILE" "$FOLDER/failed/$NEW"
        printf '%s\n' "$BODY" > "$FOLDER/failed/$NEW.answer.json"
        log "$BASE: refused, see failed/$NEW.answer.json"
        RESULT=1 ;;
      409)
        if [[ "$BODY" == *DUPLICATE_FILE* ]]; then
          mv "$FILE" "$FOLDER/done/$NEW"
          log "$BASE: was already loaded before"
        else
          log "$BASE: the partner is still busy, stopped. The files stay for the next run"
          exit 1
        fi ;;
      500)
        RESULT=1
        if [ -n "$OFTEN" ]; then   # not again every few minutes
          mv "$FILE" "$FOLDER/failed/$NEW"
          printf '%s\n' "$BODY" > "$FOLDER/failed/$NEW.answer.json"
          log "$BASE: failed in the service, moved to failed/. Put it back to try again"
        else
          log "$BASE: failed in the service, the file stays for the next run"
        fi ;;
      401|403|404)
        log "ERROR: stopped, check API_KEY and PARTNER"
        exit 1 ;;
      *)
        log "ERROR: stopped, no good answer. The files stay for the next run"
        exit 1 ;;
    esac
  done
  log "Finished, $COUNT files sent"
  exit $RESULT
}

# SCHEDULE is a cron line with 6 parts, as in Spring: second minute hour day month weekday. The second is always 0.
# Each part: *  5  1,15  9-17  */2  0/2  (weekday: 0-7 or SUN-SAT, 0 and 7 = Sunday)
read_schedule() {
  local c; c="$(get SCHEDULE | tr -d "\"'" | tr -s ' \t' ' ' | sed 's/^ //; s/ $//' | tr 'a-z' 'A-Z')"
  echo "${c:-0 0 2 * * *}"
}
# Writes the values of one part as " 0 2 4 ", or fails. Usage: expand <part> <lowest> <highest>
expand() {
  local out=" " piece from to step v
  local -a pieces
  [[ "$1" =~ ^[0-9*/,-]+$ && "$1" != *, ]] || return 1
  IFS=, read -r -a pieces <<< "$1"
  for piece in "${pieces[@]}"; do
    [[ "$piece" =~ ^(\*|([0-9]{1,2})(-([0-9]{1,2}))?)(/([0-9]{1,2}))?$ ]] || return 1
    step="${BASH_REMATCH[6]:-1}"; step=$((10#$step))
    if [ "${BASH_REMATCH[1]}" = "*" ]; then
      from=$2; to=$3
    else
      from=$((10#${BASH_REMATCH[2]}))
      if [ -n "${BASH_REMATCH[4]}" ]; then to=$((10#${BASH_REMATCH[4]}))
      elif [ -n "${BASH_REMATCH[5]}" ]; then to=$3
      else to=$from; fi
    fi
    [ "$step" -ge 1 ] && [ "$from" -ge "$2" ] && [ "$to" -le "$3" ] && [ "$from" -le "$to" ] || return 1
    for (( v = from; v <= to; v += step )); do out+="$v "; done
  done
  echo "$out"
}
# Reads a schedule into MINUTES, HOURS, DAYS, MONTHS, WEEKDAYS and OFTEN. Fails when it is not valid.
parse_schedule() {
  local -a part names=(SUN MON TUE WED THU FRI SAT)
  local i w mi ho da mo we
  read -r -a part <<< "$1"
  [ ${#part[@]} -eq 6 ] && [[ "${part[0]}" =~ ^0{1,2}$ ]] || return 1
  w="${part[5]}"
  for i in 0 1 2 3 4 5 6; do w="${w//${names[$i]}/$i}"; done
  mi="$(expand "${part[1]}" 0 59)" && ho="$(expand "${part[2]}" 0 23)" && da="$(expand "${part[3]}" 1 31)" \
    && mo="$(expand "${part[4]}" 1 12)" && we="$(expand "$w" 0 7)" || return 1
  MINUTES="$mi"; HOURS="$ho"; DAYS="$da"; MONTHS="$mo"; WEEKDAYS="$we"
  [[ "$WEEKDAYS" != *" 7 "* ]] || WEEKDAYS+="0 "
  # OFTEN is set when the job runs more than once a day
  set -- $MINUTES; i=$#
  set -- $HOURS; i=$(( i * $# ))
  OFTEN=""; [ "$i" -le 1 ] || OFTEN=1
}
# Sets NEXT to the next run after now. Fails when there is none in the next 366 days, for example 31 February.
plan() {
  local d day dom month dow now_h now_m h m
  read -r now_h now_m <<< "$(date '+%H %M')"
  local now=$(( 10#$now_h * 60 + 10#$now_m ))
  for (( d = 0; d <= 366; d++ )); do
    read -r day dom month dow <<< "$(date -d "12:00 today + $d days" '+%Y-%m-%d %d %m %w')"
    [[ "$DAYS" == *" $((10#$dom)) "* && "$MONTHS" == *" $((10#$month)) "* && "$WEEKDAYS" == *" $dow "* ]] || continue
    for (( h = 0; h < 24; h++ )); do
      [[ "$HOURS" == *" $h "* ]] || continue
      for (( m = 0; m < 60; m++ )); do
        [[ "$MINUTES" == *" $m "* ]] || continue
        if [ "$d" -gt 0 ] || [ $(( h * 60 + m )) -gt "$now" ]; then
          NEXT="$(date -d "$day $h:$m" +%s)"
          log "${1}Next run: $(date -d "@$NEXT" '+%F %H:%M')"
          return 0
        fi
      done
    done
  done
  return 1
}
OFTEN=""

case "$ACTION" in
  now)
    rm -f "$STOP_FILE"
    ( job )
    exit $? ;;
  stop)
    if [ -d "$HERE/logs/$NAME.daily.lock" ]; then
      touch "$STOP_FILE"
      echo "The script of $NAME stops within 20 seconds"
    else
      echo "The script of $NAME is not running"
    fi
    exit 0 ;;
  "") ;;
  *) echo "Usage: bash run-client-job.sh <client> [now|stop]"; exit 2 ;;
esac

# Keep running and start the job at the times of SCHEDULE.
if [ -z "$(get SCHEDULE)" ] && [ -n "$(get RUN_AT)$(get RUN_EVERY_MINUTES)" ]; then
  log "ERROR: RUN_AT and RUN_EVERY_MINUTES are no longer used. Use one line, for example SCHEDULE=0 0 2 * * *"
  exit 2
fi
WHEN="$(read_schedule)"
if ! parse_schedule "$WHEN"; then
  log "ERROR: SCHEDULE '$WHEN' is not valid. Example for 02:00 every day: 0 0 2 * * *"
  exit 2
fi
if ! take_lock "$HERE/logs/$NAME.daily.lock"; then
  log "The script of this client is already running"
  exit 0
fi
trap 'rmdir "$HERE/logs/$NAME.daily.lock" 2>/dev/null; rm -f "$STOP_FILE"' EXIT
trap 'exit 130' INT TERM
rm -f "$STOP_FILE"
log "Script started, schedule: $WHEN"
plan || { log "ERROR: this schedule has no date in the next year"; exit 2; }
BAD=""
while true; do
  pause 10
  W="$(read_schedule)"
  if [ "$W" != "$WHEN" ] && [ "$W" != "$BAD" ]; then
    if parse_schedule "$W" && plan "Schedule changed to $W. "; then
      WHEN="$W"; BAD=""
    else
      BAD="$W"
      parse_schedule "$WHEN"
      log "SCHEDULE '$W' is not valid, still using $WHEN"
    fi
  fi
  if [ "$(date +%s)" -ge "$NEXT" ]; then
    [ -n "$OFTEN" ] || log "Run started"
    ( job )
    if [ $? -eq 3 ]; then plan "No new files. "; else plan; fi
  fi
done
