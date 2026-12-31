#!/bin/bash
# Plays the app in a running emulator against a local server and saves screenshots to
# app/build/screenshots. Usage: ./playthrough.sh [escape|deckRunsOut|offline|tokenIsStored|cellBlock|deletion ...]
# Installs with notifications allowed (-g), so that the question never covers the game.
# Needs JAVA_HOME, ANDROID_HOME and Node 24 as `node`.
set -euo pipefail
cd "$(dirname "$0")"
ADB=("$ANDROID_HOME/platform-tools/adb" -e)
APP=net.muhku.vankilapako
[ $# -gt 0 ] || set -- tokenIsStored escape deckRunsOut cellBlock deletion offline
./gradlew -q assembleDebug assembleDebugAndroidTest
"${ADB[@]}" install -r -g app/build/outputs/apk/debug/app-debug.apk >/dev/null
"${ADB[@]}" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null
mkdir -p app/build/screenshots
server=""
trap '[ -z "$server" ] || kill "$server" 2>/dev/null || true' EXIT
for name in "$@"; do
  case $name in
    escape|cellBlock|deletion) deck="QH 7D KH 2D 10H AD 9H 4D JH 5H 3D 8H" ;;
    deckRunsOut) deck="QH 2S 7D KH 2D 10H AD 9H 4D JH 5H" ;;
    *) deck="" ;;
  esac
  if [ -n "$deck" ]; then
    TEST_DECK="$deck" PORT=5055 DB_PATH="$(mktemp -d)/game.db" node ../server/src/main.ts & server=$!
    curl -s --retry 20 --retry-connrefused --retry-delay 1 localhost:5055/healthz >/dev/null
  fi
  result=$("${ADB[@]}" shell am instrument -w -e class "$APP.PlaythroughTest#$name" "$APP.test/androidx.test.runner.AndroidJUnitRunner")
  if [ -n "$server" ]; then kill "$server"; wait "$server" || true; server=""; fi
  "${ADB[@]}" pull "/sdcard/Android/data/$APP/files/." app/build/screenshots >/dev/null 2>&1 || true
  if grep -q '^OK (1 test)' <<<"$result"; then echo "$name passed"; else echo "$name FAILED"; echo "$result"; exit 1; fi
done
