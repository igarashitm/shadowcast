#!/usr/bin/env bash
# Creates (once) and boots the fixed demo AVD, then prepares it for clean frames: light theme,
# status-bar demo mode (fixed clock, full battery, no notifications). Leaves the emulator running.
# Used by record.sh; CI (build.yml, e2e) boots the same image and device with android-emulator-runner.
#
#   scripts/demo/emulator.sh [--window]   # headless by default
#
# The image, device profile and GPU mode are pinned to the combination that boots headless (README).
set -euo pipefail

: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
AVD=${DEMO_AVD:-shadowcast-demo}
IMAGE=${DEMO_IMAGE:-"system-images;android-35;google_apis;x86_64"}
DEVICE=${DEMO_DEVICE:-pixel_5}
adb="$ANDROID_HOME/platform-tools/adb"
avdmanager="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
emulator="$ANDROID_HOME/emulator/emulator"

if ! "$emulator" -list-avds | grep -qx "$AVD"; then
  echo "Creating AVD $AVD ($DEVICE, $IMAGE)"
  echo no | "$avdmanager" create avd -n "$AVD" -k "$IMAGE" -d "$DEVICE" --force >/dev/null
  config="${ANDROID_AVD_HOME:-$HOME/.android/avd}/$AVD.avd/config.ini"
  sed -i '/^hw.ramSize=/d; /^hw.cpu.ncore=/d' "$config"
  printf 'hw.ramSize=4096\nhw.cpu.ncore=4\n' >>"$config"
fi

if ! "$adb" devices | grep -q '^emulator-'; then
  display=(-no-window)
  [[ ${1:-} == --window ]] && display=()
  echo "Booting $AVD"
  setsid nohup "$emulator" -avd "$AVD" "${display[@]}" -no-snapshot -no-boot-anim -gpu swangle_indirect \
    -no-audio -camera-back none -camera-front none >"${TMPDIR:-/tmp}/shadowcast-demo-emulator.log" 2>&1 &
fi

"$adb" wait-for-device
until [[ $("$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; do sleep 2; done
echo "Booted"

"$adb" shell cmd uimode night no >/dev/null
"$adb" shell settings put global sysui_demo_allowed 1
demo() { "$adb" shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 0930
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e mobile hide
demo notifications -e visible false
