#!/usr/bin/env bash
# Records the README screencast and stills (#75) on the demo emulator with the synthetic test
# podcast, into docs/media/ (or $DEMO_OUT). Needs the Android SDK, Maestro and ffmpeg; see README.md.
#
#   scripts/demo/record.sh
#
# $DEMO_APK installs that APK instead of building one (CI's build.yml, run by hand with "record").
#
# The app transcribes the episode on the device with Parakeet TDT 110M (provision.sh --ondevice,
# feed-ondevice.xml). Maestro prepares the app (flows/demo/prepare.yaml); screenplay.py then plays
# the script while this records the screen. The Maestro flows never record, so they also run as
# tests (#76).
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

flow() { "$maestro" test -e "FEED_URL=http://10.0.2.2:$port/feed-ondevice.xml" "$here/flows/$1" >"$work/maestro.log" 2>&1 || {
  tail -30 "$work/maestro.log"
  exit 1
}; }

version=$("$maestro" --version 2>/dev/null | tail -1)
[[ $version == "$MAESTRO_VERSION" ]] || echo "Warning: Maestro $version; the flows are tested with $MAESTRO_VERSION" >&2

"$here/emulator.sh"
apk=${DEMO_APK:-}
if [[ -z $apk ]]; then
  (cd "$root" && ./gradlew -q :app:assembleDebug)
  apk="$root/app/build/outputs/apk/debug/app-debug.apk"
fi
"$adb" install -r -g "$apk" >/dev/null

python3 "$here/serve.py" --port "$port" >"$work/serve.log" 2>&1 &
server=$!
until curl -sf -o /dev/null "http://127.0.0.1:$port/feed.xml"; do sleep 0.2; done

echo "Preparing the app"
"$here/provision.sh" --ondevice --no-ahead
flow demo/prepare.yaml

echo "Recording"
"$adb" shell rm -f /sdcard/demo.mp4
"$adb" shell screenrecord --bit-rate 8000000 /sdcard/demo.mp4 &
recorder=$!
# On the emulator, screenrecord captures a frame only when something redraws, and misses some
# windows' animations (the lookup sheet appeared seconds late). Ticking the demo clock in the
# status bar, which is cropped off below, keeps frames coming.
(while :; do
  for hhmm in 0931 0932; do
    "$adb" shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm "$hhmm" >/dev/null 2>&1
  done
done) &
ticker=$!
sleep 1
python3 "$here/screenplay.py" "$work"
sleep 1
kill "$ticker" 2>/dev/null || true
wait "$ticker" 2>/dev/null || true
"$adb" shell pkill -INT screenrecord || true
wait "$recorder" || true
sleep 1
"$adb" pull /sdcard/demo.mp4 "$work/demo.mp4" >/dev/null
[[ -n ${DEMO_RAW:-} ]] && cp "$work/demo.mp4" "$DEMO_RAW"

echo "Converting"
bar() { "$adb" shell dumpsys window | sed -n "s/.*type=$1 frame=\[0,\([0-9]*\)\]\[[0-9]*,\([0-9]*\)\].*/\1 \2/p" | head -1; }
read -r _ top <<<"$(bar statusBars)"
read -r nav_top nav_bottom <<<"$(bar navigationBars)"
crop="crop=iw:ih-${top:-0}-$((${nav_bottom:-0} - ${nav_top:-0})):0:${top:-0}"
# Stretches where nothing on screen moves (reading the UI, the Pause to repeat hold) keep at most
# $keep seconds each: mpdecimate keeps only frames that differ from the last kept one, so a long
# gap between kept frames is such a stretch.
keep=${DEMO_KEEP:-1.5}
fps=${DEMO_FPS:-12}
end=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$work/demo.mp4")
select=$(ffmpeg -hide_banner -i "$work/demo.mp4" -vf "$crop,fps=$fps,mpdecimate,showinfo" -f null - 2>&1 |
  sed -n 's/.*pts_time:\([0-9.]*\).*/\1/p' |
  python3 -c '
import sys
keep = float(sys.argv[1])
times = [float(line) for line in sys.stdin if line.strip()]
end = float(sys.argv[2])
cuts = [(a + keep, b) for a, b in zip(times, times[1:] + [end]) if b - a > keep]
print("not(" + "+".join(f"between(t,{a:.3f},{b - 0.05:.3f})" for a, b in cuts) + ")" if cuts else "1")
' "$keep" "$end")
mkdir -p "$out"
quality=${DEMO_QUALITY:-60}
while :; do
  ffmpeg -loglevel error -y -i "$work/demo.mp4" -an \
    -vf "$crop,tpad=stop_mode=clone:stop_duration=${DEMO_TAIL:-2},fps=$fps,select='$select',setpts=N/($fps*TB),scale=${DEMO_WIDTH:-480}:-2:flags=lanczos" \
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
