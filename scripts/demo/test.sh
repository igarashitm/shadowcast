#!/usr/bin/env bash
# Runs the Maestro flows (#76) on both feed variants: the publisher transcript (feed.xml) and
# on-device transcription with Parakeet TDT 110M (feed-ondevice.xml). Each flow starts from an app
# reset by provision.sh. Expects the emulator (emulator.sh) with a debug build installed.
#
#   scripts/demo/test.sh [publisher|ondevice ...] [-- FLOW ...]   # default: both variants, every flow
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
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
((${#flows[@]})) || flows=(library player lookup)

server=
trap '[[ -n $server ]] && kill "$server" 2>/dev/null || true' EXIT
if ! curl -sf -o /dev/null "http://127.0.0.1:$port/feed.xml"; then
  python3 "$here/serve.py" --port "$port" >/dev/null 2>&1 &
  server=$!
  until curl -sf -o /dev/null "http://127.0.0.1:$port/feed.xml"; do sleep 0.2; done
fi

failed=0
for variant in "${variants[@]}"; do
  case $variant in
    publisher) feed=feed.xml provision=() ;;
    ondevice) feed=feed-ondevice.xml provision=(--ondevice) ;;
    *) echo "Unknown variant $variant" >&2; exit 2 ;;
  esac
  for flow in "${flows[@]}"; do
    "$here/provision.sh" "${provision[@]}" >/dev/null
    start=$SECONDS
    if "$maestro" test -e "VARIANT=$variant" -e "FEED_URL=http://10.0.2.2:$port/$feed" \
      "$here/flows/$flow.yaml" >"${TMPDIR:-/tmp}/shadowcast-$variant-$flow.log" 2>&1; then
      echo "PASS $variant $flow ($((SECONDS - start)) s)"
    else
      echo "FAIL $variant $flow ($((SECONDS - start)) s), log: ${TMPDIR:-/tmp}/shadowcast-$variant-$flow.log"
      failed=1
    fi
  done
done
exit $failed
