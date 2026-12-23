#!/usr/bin/env bash
# Boots the nzbplus_tablet AVD headless and waits until Android has finished booting.
# Usage: tools/emulator/start.sh [--window]   (env: AVD, EMU_PORT, EMU_GPU, BOOT_TIMEOUT)
set -euo pipefail
source "$(dirname "$0")/env.sh"

WINDOW=(-no-window)
[ "${1:-}" = "--window" ] && WINDOW=()
BOOT_TIMEOUT="${BOOT_TIMEOUT:-300}"

if "$ADB" devices | grep -q "^$SERIAL[[:space:]]device"; then
  if [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    echo "$SERIAL is already running ($("$ADB" -s "$SERIAL" emu avd name 2>/dev/null | head -1 | tr -d '\r'))"
    exit 0
  fi
fi

[ -x "$EMULATOR" ] || { echo "emulator not installed; run tools/emulator/setup.sh" >&2; exit 1; }
"$EMULATOR" -list-avds | grep -qx "$AVD" || { echo "AVD $AVD not found; run tools/emulator/setup.sh" >&2; exit 1; }

echo "starting $AVD on $SERIAL (log: $EMU_LOG)"
# setsid: own session, so the emulator survives the shell/terminal that started it.
nohup python3 -c 'import os, sys; os.setsid(); os.execvp(sys.argv[1], sys.argv[1:])' "$EMULATOR" -avd "$AVD" -port "$EMU_PORT" "${WINDOW[@]}" -no-audio -no-snapshot-save \
  -no-boot-anim -gpu "${EMU_GPU:-auto}" >"$EMU_LOG" 2>&1 &
EMU_PID=$!
disown "$EMU_PID" 2>/dev/null || true

"$ADB" start-server >/dev/null
deadline=$((SECONDS + BOOT_TIMEOUT))
until [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
  if ! kill -0 "$EMU_PID" 2>/dev/null; then
    echo "emulator exited during boot; last log lines:" >&2
    tail -20 "$EMU_LOG" >&2
    exit 1
  fi
  if [ $SECONDS -ge $deadline ]; then
    echo "boot not completed after ${BOOT_TIMEOUT}s (see $EMU_LOG)" >&2
    exit 1
  fi
  sleep 3
done
# Keep the screen on and skip animations, handy for UI tests.
"$ADB" -s "$SERIAL" shell svc power stayon true >/dev/null 2>&1 || true
"$ADB" -s "$SERIAL" shell input keyevent 82 >/dev/null 2>&1 || true
echo "$SERIAL booted (pid $EMU_PID, $(("$ADB" -s "$SERIAL" shell wm size | tr -d '\r') || true))"
