#!/bin/bash
# Plays the app in the simulator against a local server and saves screenshots to build/screenshots.
# Usage: ./playthrough.sh [testEscape|testDeckRunsOut|testConnectionLost|testCellBlock|testOffline ...]   Needs Node 24 as `node`.
set -euo pipefail
cd "$(dirname "$0")"
DEVICE="${DEVICE:-iPhone 16}"
XCODE=(xcodebuild -project Vankilapako.xcodeproj -scheme VankilapakoUITests -destination "platform=iOS Simulator,name=$DEVICE" -derivedDataPath build)
[ $# -gt 0 ] || set -- testEscape testDeckRunsOut testConnectionLost testCellBlock testOffline
xcodegen -q
"${XCODE[@]}" build-for-testing -quiet
mkdir -p build/screenshots
server=""
trap '[ -z "$server" ] || kill "$server" 2>/dev/null || true' EXIT
for name in "$@"; do
  data=$(mktemp -d)
  case $name in
    testEscape|testConnectionLost|testCellBlock) deck="QH 7D KH 2D 10H AD 9H 4D JH 5H 3D 8H" ;;
    testDeckRunsOut) deck="QH 2S 7D KH 2D 10H AD 9H 4D JH 5H" ;;
    *) deck="" ;;
  esac
  if [ $name = testConnectionLost ]; then
    # Up until the first guess, then down for 12 seconds.
    (
      export TEST_DECK="$deck" PORT=5055 DB_PATH="$data/game.db"
      trap 'kill $child 2>/dev/null; exit 0' TERM
      node ../server/src/main.ts & child=$!
      until [ "$(sqlite3 "$DB_PATH" 'SELECT count(*) FROM guesses' 2>/dev/null)" = 1 ]; do sleep 0.3; done
      kill $child; sleep 12
      node ../server/src/main.ts & child=$!
      wait
    ) & server=$!
  elif [ -n "$deck" ]; then
    TEST_DECK="$deck" PORT=5055 DB_PATH="$data/game.db" node ../server/src/main.ts & server=$!
  fi
  [ -z "$deck" ] || curl -s --retry 20 --retry-connrefused --retry-delay 1 localhost:5055/healthz >/dev/null
  status=0
  "${XCODE[@]}" test-without-building -only-testing "VankilapakoUITests/PlaythroughTests/$name" \
    -resultBundlePath "$data/result" >"$data/log" 2>&1 || status=$?
  grep -E "error:|Test Case.*(passed|failed)" "$data/log" || true
  xcrun xcresulttool export attachments --path "$data/result" --output-path "$data/images" >/dev/null
  node -e '
    const fs = require("fs"), dir = process.argv[1];
    for (const test of JSON.parse(fs.readFileSync(dir + "/manifest.json")))
      for (const a of test.attachments)
        fs.copyFileSync(dir + "/" + a.exportedFileName, "build/screenshots/" + a.suggestedHumanReadableName.split("_")[0] + ".png");
  ' "$data/images"
  if [ -n "$server" ]; then kill "$server"; wait "$server" || true; server=""; fi
  [ $status -eq 0 ] || exit $status
done
