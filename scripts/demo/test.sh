#!/usr/bin/env bash
# Runs the Maestro flows (#76) on both feed variants: the publisher transcript (feed.xml) and
# on-device transcription with Parakeet TDT 110M (feed-ondevice.xml). Each flow starts from an app
# reset by provision.sh. Expects the emulator (emulator.sh) with a debug build installed. A flow
# that runs longer than $DEMO_FLOW_TIMEOUT seconds (600) fails. Maestro's output is shown as it runs;
# its log, debug output (screenshots) and, for a failed flow, logcat with the app's debug log, a
# screenshot and the view tree go to $TMPDIR.
#
#   scripts/demo/test.sh [publisher|ondevice ...] [-- FLOW ...]   # default: both variants, every flow
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
adb="$ANDROID_HOME/platform-tools/adb"
maestro=${MAESTRO:-$(command -v maestro || echo "$HOME/.maestro/bin/maestro")}
port=${DEMO_PORT:-8000}
variants=()
flows=()
while (($#)); do
  if [[ $1 == -- ]]; then
    shift
    flows=("$@")
    break
  fi
  variants+=("$1")
  shift
done
((${#variants[@]})) || variants=(publisher ondevice)
((${#flows[@]})) || flows=(library player lookup pause-to-repeat up-next dictionary-offer)
# Flows that don't depend on where the transcript comes from run on the publisher variant only.
publisher_only=" pause-to-repeat up-next dictionary-offer "

server=
trap '[[ -n $server ]] && kill "$server" 2>/dev/null || true' EXIT
logs=${TMPDIR:-/tmp}
flow_timeout=${DEMO_FLOW_TIMEOUT:-600}
if ! curl -sf -o /dev/null "http://127.0.0.1:$port/feed.xml"; then
  echo "Starting the feed server on port $port"
  python3 "$here/serve.py" --port "$port" >"$logs/shadowcast-serve.log" 2>&1 &
  server=$!
  for _ in $(seq 150); do
    curl -sf -o /dev/null "http://127.0.0.1:$port/feed.xml" && break
    kill -0 "$server" 2>/dev/null || { cat "$logs/shadowcast-serve.log" >&2; exit 1; }
    sleep 0.2
  done
  curl -sf -o /dev/null "http://127.0.0.1:$port/feed.xml" || { echo "The feed server didn't start" >&2; exit 1; }
fi

failed=0
for variant in "${variants[@]}"; do
  case $variant in
    publisher) feed=feed.xml provision=() ;;
    ondevice) feed=feed-ondevice.xml provision=(--ondevice) ;;
    *) echo "Unknown variant $variant" >&2; exit 2 ;;
  esac
  for flow in "${flows[@]}"; do
    if [[ $variant == ondevice && $publisher_only == *" $flow "* ]]; then continue; fi
    echo "Running $variant $flow"
    timeout 300 "$here/provision.sh" "${provision[@]}" >/dev/null
    start=$SECONDS
    log="$logs/shadowcast-$variant-$flow.log"
    "$adb" logcat -c
    if timeout "$flow_timeout" "$maestro" test -e "VARIANT=$variant" -e "FEED_URL=http://10.0.2.2:$port/$feed" \
      --debug-output "$logs/shadowcast-$variant-$flow" "$here/flows/$flow.yaml" </dev/null 2>&1 | tee "$log" | sed -u 's/^/  /'; then
      echo "PASS $variant $flow ($((SECONDS - start)) s)"
    else
      echo "FAIL $variant $flow ($((SECONDS - start)) s), logs: $logs/shadowcast-$variant-$flow*"
      "$adb" logcat -d >"$logs/shadowcast-$variant-$flow.logcat" 2>&1 || true
      "$adb" exec-out screencap -p >"$logs/shadowcast-$variant-$flow.png" 2>/dev/null || true
      "$adb" exec-out uiautomator dump /dev/tty >"$logs/shadowcast-$variant-$flow.xml" 2>/dev/null || true
      failed=1
    fi
  done
done
exit $failed
