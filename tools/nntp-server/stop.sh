#!/usr/bin/env bash
# Stops the server started by start.sh.
set -euo pipefail
PIDFILE="$(cd "$(dirname "$0")" && pwd)/server.pid"
if [ -f "$PIDFILE" ] && kill "$(cat "$PIDFILE")" 2>/dev/null; then
  echo "stopped pid $(cat "$PIDFILE")"
else
  echo "no running server found via $PIDFILE"
fi
rm -f "$PIDFILE"
