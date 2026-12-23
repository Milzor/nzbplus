#!/usr/bin/env bash
# Starts the NNTP test server detached (nohup) with the standard credentials and store.
# Extra arguments are passed to server.py, e.g. --latency-ms 50 --rate-limit 2000000.
# Log: tools/nntp-server/server.log, PID: tools/nntp-server/server.pid
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
PIDFILE="$HERE/server.pid"
if [ -f "$PIDFILE" ] && kill -0 "$(cat "$PIDFILE")" 2>/dev/null; then
  echo "server already running (pid $(cat "$PIDFILE")); use stop.sh first"
  exit 0
fi
# setsid: own session, so the server survives the shell/terminal that started it.
nohup python3 -c 'import os, sys; os.setsid(); os.execvp(sys.argv[1], sys.argv[1:])' \
  python3 "$HERE/server.py" --user "${NNTP_USER:-nzbplus}" --password "${NNTP_PASSWORD:-test123}" \
  "$@" >>"$HERE/server.log" 2>&1 </dev/null &
echo $! >"$PIDFILE"
sleep 1
kill -0 "$(cat "$PIDFILE")" 2>/dev/null || { echo "server failed to start:"; tail -5 "$HERE/server.log"; exit 1; }
echo "NNTP server running, pid $(cat "$PIDFILE"), log $HERE/server.log"
