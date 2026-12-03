#!/usr/bin/env bash
# Resets the installed debug app to a clean state for a flow or a recording, and with --ondevice
# also gives it the Parakeet TDT 110M model and Parakeet as its engine, as if the user had
# downloaded it in the app (the in-app download is skipped).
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

"$adb" shell pm clear "$app" >/dev/null
[[ ${1:-} == --ondevice ]] || exit 0

folder=$(python3 "$here/models.py" fetch "$model")
staging=/data/local/tmp/shadowcast-model
"$adb" shell rm -rf "$staging"
"$adb" push "$folder/." "$staging/" >/dev/null 2>&1
"$adb" shell chmod -R a+rX "$staging"
"$adb" shell run-as "$app" sh -c "'mkdir -p files/models/asr/$model && cp $staging/* files/models/asr/$model/ && chmod 600 files/models/asr/$model/*'"
"$adb" shell rm -rf "$staging"

key() {
  local value
  value=$(sed -n "s/.*const val $1 = \"\([^\"]*\)\".*/\1/p" "$sources/settings/AppSettings.kt")
  [[ -n $value ]] || { echo "No $1 in AppSettings.kt" >&2; exit 1; }
  echo "$value"
}
engine=$(sed -n 's/.*PARAKEET("\([^"]*\)".*/\1/p' "$sources/asr/EngineChoice.kt")
[[ -n $engine ]] || { echo "No PARAKEET engine key in EngineChoice.kt" >&2; exit 1; }
"$adb" shell run-as "$app" sh -c "'mkdir -p shared_prefs && cat > shared_prefs/settings.xml'" <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="$(key KEY_ENGINE)">$engine</string>
    <string name="$(key KEY_PARAKEET_MODEL)">$model</string>
    <boolean name="$(key KEY_ASKED_PARAKEET)" value="true" />
    <boolean name="$(key KEY_TRANSCRIBE_AHEAD)" value="$([[ ${2:-} == --no-ahead ]] && echo false || echo true)" />
</map>
EOF
echo "Provisioned $model with the Parakeet engine"
