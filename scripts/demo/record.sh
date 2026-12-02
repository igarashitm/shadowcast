#!/usr/bin/env bash
# Records the README screencast and stills (#75) on the demo emulator with the synthetic test
# podcast, into docs/media/ (or $DEMO_OUT). Needs the Android SDK, Maestro and ffmpeg; see README.md.
#
#   scripts/demo/record.sh
#
# Maestro prepares the app (flows/demo/prepare.yaml); screenplay.py then plays the script while
# this records the screen. The Maestro flows never record, so they also run as tests (#76).
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export ANDROID_HOME
adb="$ANDROID_HOME/platform-tools/adb"
maestro=${MAESTRO:-$(command -v maestro || echo "$HOME/.maestro/bin/maestro")}
out=${DEMO_OUT:-$root/docs/media}
port=${DEMO_PORT:-8000}
MAESTRO_VERSION=2.13.0
work=$(mktemp -d)
server=

cleanup() {
  [[ -n $server ]] && kill "$server" 2>/dev/null || true
  rm -rf "$work"
}
trap cleanup EXIT

flow() { "$maestro" test -e "FEED_URL=http://10.0.2.2:$port/feed.xml" "$here/flows/$1" >"$work/maestro.log" 2>&1 || {
  tail -30 "$work/maestro.log"
  exit 1
}; }

version=$("$maestro" --version 2>/dev/null | tail -1)
[[ $version == "$MAESTRO_VERSION" ]] || echo "Warning: Maestro $version; the flows are tested with $MAESTRO_VERSION" >&2

"$here/emulator.sh"
(cd "$root" && ./gradlew -q :app:assembleDebug)
"$adb" install -r -g "$root/app/build/outputs/apk/debug/app-debug.apk" >/dev/null

python3 "$here/serve.py" --port "$port" >"$work/serve.log" 2>&1 &
server=$!
until curl -sf -o /dev/null "http://127.0.0.1:$port/feed.xml"; do sleep 0.2; done

echo "Preparing the app"
flow demo/prepare.yaml

echo "Recording"
"$adb" shell rm -f /sdcard/demo.mp4
"$adb" shell screenrecord --bit-rate 8000000 /sdcard/demo.mp4 &
recorder=$!
sleep 1
python3 "$here/screenplay.py" "$work"
"$adb" shell pkill -INT screenrecord || true
wait "$recorder" || true
sleep 1
"$adb" pull /sdcard/demo.mp4 "$work/demo.mp4" >/dev/null

echo "Converting"
status_bar=$("$adb" shell dumpsys window | sed -n 's/.*type=statusBars frame=\[0,0\]\[[0-9]*,\([0-9]*\)\].*/\1/p' | head -1)
crop="crop=iw:ih-${status_bar:-0}:0:${status_bar:-0}"
mkdir -p "$out"
quality=${DEMO_QUALITY:-60}
while :; do
  ffmpeg -loglevel error -y -i "$work/demo.mp4" -an \
    -vf "$crop,setpts=PTS/${DEMO_SPEED:-1},fps=${DEMO_FPS:-12},scale=${DEMO_WIDTH:-480}:-2:flags=lanczos" \
    -c:v libwebp_anim -lossless 0 -q:v "$quality" -compression_level 6 -loop 0 "$out/demo.webp"
  size=$(stat -c %s "$out/demo.webp")
  ((size <= 4 * 1024 * 1024 || quality <= 20)) && break
  quality=$((quality - 10))
done
for still in library player lookup; do
  ffmpeg -loglevel error -y -i "$work/$still.png" -vf "$crop,scale=${DEMO_STILL_WIDTH:-540}:-2:flags=lanczos" \
    "$out/$still.png"
done
echo "Wrote $out/demo.webp ($((size / 1024)) KB, quality $quality) and $out/{library,player,lookup}.png"
