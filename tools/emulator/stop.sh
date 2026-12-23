#!/usr/bin/env bash
# Stops the emulator started by start.sh.
set -euo pipefail
source "$(dirname "$0")/env.sh"

if ! "$ADB" devices | grep -q "^$SERIAL[[:space:]]"; then
  echo "$SERIAL is not running"
  exit 0
fi
"$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1 || true
for _ in $(seq 1 30); do
  "$ADB" devices | grep -q "^$SERIAL[[:space:]]" || { echo "$SERIAL stopped"; exit 0; }
  sleep 1
done
echo "$SERIAL still listed after 30s; kill the qemu process manually" >&2
exit 1
