#!/usr/bin/env bash
# Installs the emulator + arm64 Android 36 system image and creates the nzbplus_tablet AVD.
# Safe to run again; existing parts are skipped.
set -euo pipefail
source "$(dirname "$0")/env.sh"

ANDROID_CLI="${ANDROID_CLI:-$HOME/.local/bin/android}"
SDKMANAGER="$SDK/cmdline-tools/latest/bin/sdkmanager"
AVDMANAGER="$SDK/cmdline-tools/latest/bin/avdmanager"
IMAGE_DIR="$SDK/$(echo "$SYSTEM_IMAGE" | tr ';' '/')"
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || true)}"

if [ ! -x "$EMULATOR" ] || [ ! -d "$IMAGE_DIR" ]; then
  if [ -x "$ANDROID_CLI" ]; then
    "$ANDROID_CLI" --sdk="$SDK" sdk install emulator "$(echo "$SYSTEM_IMAGE" | tr ';' '/')"
  else
    yes | "$SDKMANAGER" --sdk_root="$SDK" "emulator" "$SYSTEM_IMAGE"
  fi
fi

if "$EMULATOR" -list-avds | grep -qx "$AVD"; then
  echo "AVD $AVD already exists"
else
  echo no | "$AVDMANAGER" create avd -n "$AVD" -k "$SYSTEM_IMAGE" -d "$DEVICE" --force
  CONFIG="$HOME/.android/avd/$AVD.avd/config.ini"
  # Screen like the Galaxy Tab A9+ (1920x1200, sw800dp) and enough RAM/storage for the fixtures.
  for kv in "hw.lcd.width=1920" "hw.lcd.height=1200" "hw.lcd.density=240" "hw.ramSize=4096" \
    "disk.dataPartition.size=8G" "hw.keyboard=yes" "hw.gpu.enabled=yes"; do
    key="${kv%%=*}"
    if grep -qF "$key=" "$CONFIG"; then
      sed -i '' "s|^$key=.*|$kv|" "$CONFIG"
    else
      echo "$kv" >>"$CONFIG"
    fi
  done
  echo "created AVD $AVD ($DEVICE, $SYSTEM_IMAGE)"
fi
