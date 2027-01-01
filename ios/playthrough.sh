#!/bin/bash
# Plays the app in the simulator against a local server and saves screenshots to build/screenshots.
# Usage: ./playthrough.sh [testEscape|testDeckRunsOut|testConnectionLost|testCellBlock|testOffline ...]   Needs Node 24 as `node`.
# With PUSH=YES it plays testNotifications in a build that has push notifications.
set -euo pipefail
cd "$(dirname "$0")"
DEVICE="${DEVICE:-iPhone 16}"
PUSH="${PUSH:-NO}"
BUILD=build
[ "$PUSH" = NO ] || BUILD=build/push
UDID=$(xcrun simctl list devices booted -j | node -e '
  const data = JSON.parse(require("fs").readFileSync(0, "utf8"));
  const name = process.argv[1];
  for (const list of Object.values(data.devices)) {
    const match = list.find((d) => d.state === "Booted" && d.name === name);
    if (match) { console.log(match.udid); process.exit(0); }
  }
' "$DEVICE")
DEST="${UDID:+platform=iOS Simulator,id=$UDID}"
DEST="${DEST:-platform=iOS Simulator,name=$DEVICE}"
XCODE=(xcodebuild -project Vankilapako.xcodeproj -scheme VankilapakoUITests -destination "$DEST" -derivedDataPath "$BUILD" PUSH="$PUSH")
[ "$PUSH" = NO ] || [ $# -gt 0 ] || set -- testNotifications
[ $# -gt 0 ] || set -- testEscape testDeckRunsOut testConnectionLost testCellBlock testOffline

xcodegen -c -q
"${XCODE[@]}" build-for-testing -quiet
mkdir -p build/screenshots
# iOS asks about notifications only once per installation.
if [ "$PUSH" = YES ] && [ -n "$UDID" ]; then xcrun simctl uninstall "$UDID" net.muhku.vankilapako.ios; fi

data=$(mktemp -d)
fifo="$data/ports"
mkfifo "$fifo"
server=""
cleanup() {
  [ -z "$server" ] || { kill "$server" 2>/dev/null || true; wait "$server" 2>/dev/null || true; }
  rm -rf "$data"
}
trap cleanup EXIT

# One in-process server with a control port so all tests run in a single xcodebuild session
# without colliding with a dev server on port 5055.
node --input-type=module -e '
  import { writeFileSync } from "node:fs";
  import { createServer } from "node:http";
  import { createApp } from "../server/src/http.ts";
  import { parseCard } from "../server/src/rules.ts";
  import { Store } from "../server/src/store.ts";

  let store = null;
  let game = null;
  let gamePort = 0;
  let ticks = 0;

  async function stopGame() {
    if (!game) return;
    const current = game;
    game = null;
    current.closeAllConnections();
    await new Promise((resolve) => current.close(resolve));
  }

  async function startGame() {
    if (game || !store) return;
    const app = createApp({ store, clock: () => (ticks += 3_600_000) });
    await new Promise((resolve) => app.listen(gamePort, "127.0.0.1", resolve));
    gamePort = app.address().port;
    game = app;
  }

  // Reserve a free port once and reuse it across stops/resets.
  store = new Store({ path: ":memory:" });
  await startGame();

  const control = createServer(async (req, res) => {
    try {
      let raw = "";
      for await (const chunk of req) raw += chunk;
      const body = raw ? JSON.parse(raw) : {};
      if (req.method === "POST" && req.url === "/reset") {
        await stopGame();
        store?.close();
        const deck = Array.isArray(body.deck) ? body.deck : null;
        if (deck) deck.forEach(parseCard);
        store = new Store({ path: ":memory:", ...(deck && { dealDeck: () => deck }) });
        await startGame();
      } else if (req.method === "POST" && req.url === "/stop") {
        await stopGame();
      } else if (req.method === "POST" && req.url === "/start") {
        await startGame();
      } else {
        res.writeHead(404).end();
        return;
      }
      res.writeHead(200, { "content-type": "application/json" }).end("{}");
    } catch (error) {
      res.writeHead(500, { "content-type": "application/json" }).end(JSON.stringify({ error: String(error) }));
    }
  });
  await new Promise((resolve) => control.listen(0, "127.0.0.1", resolve));
  writeFileSync(process.argv[1], `${control.address().port} ${gamePort}\n`);

  for (const signal of ["SIGINT", "SIGTERM"]) {
    process.once(signal, async () => {
      control.closeAllConnections();
      control.close();
      await stopGame();
      store?.close();
      process.exit(0);
    });
  }
' "$fifo" & server=$!

read -r control_port game_port < "$fifo"

tests=()
for name in "$@"; do
  tests+=(-only-testing "VankilapakoUITests/PlaythroughTests/$name")
done

status=0
TEST_RUNNER_PLAYTHROUGH_CONTROL="http://127.0.0.1:$control_port" \
TEST_RUNNER_PLAYTHROUGH_API="http://127.0.0.1:$game_port" \
TEST_RUNNER_PLAYTHROUGH_SCREENSHOTS="$PWD/build/screenshots" \
  "${XCODE[@]}" test-without-building -enableCodeCoverage NO "${tests[@]}" \
  >"$data/log" 2>&1 || status=$?

grep -E "error:|Test Case.*(passed|failed)" "$data/log" || true
if [ $status -ne 0 ]; then
  tail -n 40 "$data/log"
  exit $status
fi
