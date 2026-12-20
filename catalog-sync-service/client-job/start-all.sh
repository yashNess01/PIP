#!/bin/bash
# Starts the script of every client in clients/*.conf in the background. "bash start-all.sh stop" stops them all.
HERE="$(cd "$(dirname "$0")" && pwd)"
for CONF in "$HERE"/clients/*.conf; do
  [ -f "$CONF" ] || { echo "No clients/*.conf found"; exit 2; }
  NAME="$(basename "$CONF" .conf)"
  if [ "$1" = stop ]; then
    bash "$HERE/run-client-job.sh" "$NAME" stop
  elif grep -q '^API_KEY=put-the-key-here' "$CONF"; then
    echo "$NAME: not started, add the API_KEY first"
  elif ! grep -q '^SCHEDULE=' "$CONF" && grep -qE '^(RUN_AT|RUN_EVERY_MINUTES)=' "$CONF"; then
    echo "$NAME: not started, replace RUN_AT and RUN_EVERY_MINUTES with one SCHEDULE line"
  else
    nohup bash "$HERE/run-client-job.sh" "$NAME" >/dev/null 2>&1 </dev/null &
    echo "$NAME: started, log: logs/$NAME.log"
  fi
done
