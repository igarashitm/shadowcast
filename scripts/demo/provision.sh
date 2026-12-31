#!/usr/bin/env bash
# Resets the installed debug app to a clean state for a flow or a recording, with the debug menu off
# (a debug build's default is on; setting it here saves the flows a scroll through Settings that a
# slow emulator often misses) and downloads allowed on mobile data: CI's emulator sometimes comes up
# without Wi-Fi, and the app's own default waits for it. With --ondevice it also gives the app the Parakeet TDT 110M model and
# Parakeet as its engine, as if the user had downloaded it in the app (the in-app download is
# skipped).
#
#   scripts/demo/provision.sh [--ondevice [--no-ahead]]
#
# --no-ahead turns off transcribing ahead, so the episode is transcribed only once it's opened:
# the README recording shows that happening instead of a finished transcript.
#
# The model comes from models.py (checked against the app's catalogue, cached in ~/.cache). The
# setting keys are read from the app's source, so a rename can't silently leave the engine on its
# default. Needs a debug build (run-as).
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
adb="$ANDROID_HOME/platform-tools/adb"
app=io.github.igarashitm.shadowcast
model=parakeet-tdt-110m
sources="$root/app/src/main/java/io/github/igarashitm/shadowcast"

key() {
  local value
  value=$(sed -n "s/.*const val $1 = \"\([^\"]*\)\".*/\1/p" "$sources/settings/AppSettings.kt")
  [[ -n $value ]] || { echo "No $1 in AppSettings.kt" >&2; exit 1; }
  echo "$value"
}
settings=(
  "<boolean name=\"$(key KEY_DEBUG_MENU)\" value=\"false\" />"
  "<boolean name=\"$(key KEY_DOWNLOAD_UNMETERED)\" value=\"false\" />"
)

"$adb" shell pm clear "$app" >/dev/null

if [[ ${1:-} == --ondevice ]]; then
  folder=$(python3 "$here/models.py" fetch "$model")
  staging=/data/local/tmp/shadowcast-model
  "$adb" shell rm -rf "$staging"
  "$adb" push "$folder/." "$staging/" >/dev/null 2>&1
  "$adb" shell chmod -R a+rX "$staging"
  "$adb" shell run-as "$app" sh -c "'mkdir -p files/models/asr/$model && cp $staging/* files/models/asr/$model/ && chmod 600 files/models/asr/$model/*'"
  "$adb" shell rm -rf "$staging"

  engine=$(sed -n 's/.*PARAKEET("\([^"]*\)".*/\1/p' "$sources/asr/EngineChoice.kt")
  [[ -n $engine ]] || { echo "No PARAKEET engine key in EngineChoice.kt" >&2; exit 1; }
  settings+=(
    "<string name=\"$(key KEY_ENGINE)\">$engine</string>"
    "<string name=\"$(key KEY_PARAKEET_MODEL)\">$model</string>"
    "<boolean name=\"$(key KEY_ASKED_PARAKEET)\" value=\"true\" />"
    "<boolean name=\"$(key KEY_TRANSCRIBE_AHEAD)\" value=\"$([[ ${2:-} == --no-ahead ]] && echo false || echo true)\" />"
  )
fi

{
  echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>"
  echo "<map>"
  printf '    %s\n' "${settings[@]}"
  echo "</map>"
} | "$adb" shell run-as "$app" sh -c "'mkdir -p shared_prefs && cat > shared_prefs/settings.xml'"
[[ ${1:-} == --ondevice ]] && echo "Provisioned $model with the Parakeet engine"
exit 0
