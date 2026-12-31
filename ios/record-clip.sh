#!/bin/bash
# Records a 2x GIF of a realistic playthrough (3 right, wrong, 5 right, wrong -> out of cards)
# without the debug "Nollaa" button, and writes it to ../images/playthrough.gif.
# Needs Xcode 16+, XcodeGen, a booted iPhone simulator, and Node 24 as `node`.
set -euo pipefail
cd "$(dirname "$0")"

DEVICE="${DEVICE:-iPhone 16}"
OUT="${1:-../images/playthrough.gif}"
SHEET="${SHEET:-}"

# Ensure Node 24+ is used if available via nvm.
if [ "$(node -p 'parseInt(process.versions.node, 10)')" -lt 24 ]; then
  NODE24=$(ls -d "$HOME"/.nvm/versions/node/v24.*/bin 2>/dev/null | sort -V | tail -n 1 || true)
  [ -n "$NODE24" ] && export PATH="$NODE24:$PATH"
fi

UDID=$(xcrun simctl list devices booted -j | node -e '
  const data = JSON.parse(require("fs").readFileSync(0, "utf8"));
  const name = process.argv[1];
  for (const list of Object.values(data.devices)) {
    const match = list.find((d) => d.state === "Booted" && d.name === name);
    if (match) { console.log(match.udid); process.exit(0); }
  }
' "$DEVICE")

if [ -z "$UDID" ]; then
  echo "No booted simulator named '$DEVICE'. Boot one first." >&2
  exit 1
fi

DEST="platform=iOS Simulator,id=$UDID"
XCODE=(xcodebuild -project Vankilapako.xcodeproj -scheme VankilapakoUITests -destination "$DEST" -derivedDataPath build)

xcodegen -c -q
"${XCODE[@]}" build-for-testing -quiet

data=$(mktemp -d)
fifo="$data/ports"
marks="$data/marks.json"
raw_mov="$data/raw.mov"
rec_err="$data/rec.err"
mkfifo "$fifo"
server=""
recorder=""

cleanup() {
  [ -z "$recorder" ] || { kill -INT "$recorder" 2>/dev/null || true; wait "$recorder" 2>/dev/null || true; }
  [ -z "$server" ] || { kill "$server" 2>/dev/null || true; wait "$server" 2>/dev/null || true; }
  rm -rf "$data"
}
trap cleanup EXIT

# In-process server with a real 52-card deck: 33 cards pre-played so 19 remain,
# leaving room for 3 right + 1 wrong (15 left), 5 right + 1 wrong (9 left -> out).
node --input-type=module -e '
  import { writeFileSync } from "node:fs";
  import { createServer } from "node:http";
  import { createApp } from "../server/src/http.ts";
  import { colorOf, parseCard } from "../server/src/rules.ts";
  import { Store } from "../server/src/store.ts";

  // 10 cards played on camera: R, R, B, R(wrong), B, R, B, B, R, B(wrong -> 9 left -> out).
  const live = ["QH", "3D", "7S", "KD", "AC", "9H", "10C", "JS", "6H", "8C"];
  const all = ["H", "D", "S", "C"].flatMap((s) =>
    ["A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"].map((r) => r + s),
  );
  const rest = all.filter((c) => !live.includes(c));
  // Deterministic realistic order for the 33 pre-played cards and 9 remaining cards.
  const pre = rest.slice(0, 33);
  const tail = rest.slice(33);
  const deck = [...pre, ...live, ...tail];
  if (deck.length !== 52) throw new Error(`Expected 52 cards, got ${deck.length}`);

  // Start at 18:15:30 Helsinki time so the countdown reads ~05:44:xx.
  const baseMs = Date.parse("2026-12-31T16:15:30Z");
  const startWall = Date.now();
  const now = () => new Date(baseMs + (Date.now() - startWall));

  const store = new Store({ path: ":memory:", now, dealDeck: () => deck });
  const origCreate = store.createPlayer.bind(store);
  store.createPlayer = () => {
    const token = origCreate();
    const id = store.findPlayer(token);
    const today = store.today(id);
    // Pre-play the first 33 cards so the discard pile and remaining 19 cards are genuine.
    for (let i = 0; i < 33; i++) {
      const actual = colorOf(parseCard(deck[i]));
      const guess = actual === "red" ? "black" : "red";
      store.guess(id, { date: today.date, index: i, color: guess });
    }
    return token;
  };

  const game = createApp({ store });
  await new Promise((resolve) => game.listen(0, "127.0.0.1", resolve));
  const gamePort = game.address().port;

  const markLog = {};
  const control = createServer(async (req, res) => {
    let raw = "";
    for await (const chunk of req) raw += chunk;
    const body = raw ? JSON.parse(raw) : {};
    if (req.method === "POST" && req.url === "/mark" && typeof body.event === "string") {
      markLog[body.event] = Date.now() / 1000;
      writeFileSync(process.argv[2], JSON.stringify(markLog));
      res.writeHead(200, { "content-type": "application/json" }).end("{}");
      return;
    }
    res.writeHead(404).end();
  });
  await new Promise((resolve) => control.listen(0, "127.0.0.1", resolve));
  writeFileSync(process.argv[1], `${control.address().port} ${gamePort}\n`);

  for (const signal of ["SIGINT", "SIGTERM"]) {
    process.once(signal, () => {
      control.close();
      game.close();
      store.close();
      process.exit(0);
    });
  }
' "$fifo" "$marks" & server=$!

read -r control_port game_port < "$fifo"

# Start recording before the test launches the app so no intro frames are missed.
xcrun simctl io "$UDID" recordVideo --codec=h264 --mask=ignored --force "$raw_mov" 2>"$rec_err" &
recorder=$!

# Wait for simctl to report the first frame is captured, and note that exact wall clock time.
for _ in $(seq 1 100); do
  if grep -q "Recording started" "$rec_err" 2>/dev/null; then
    break
  fi
  sleep 0.05
done
rec_start=$(node -p 'Date.now() / 1000')

status=0
TEST_RUNNER_PLAYTHROUGH_CONTROL="http://127.0.0.1:$control_port" \
TEST_RUNNER_PLAYTHROUGH_API="http://127.0.0.1:$game_port" \
  "${XCODE[@]}" test-without-building -enableCodeCoverage NO \
  -only-testing "VankilapakoUITests/ClipTests/testReadmeClip" \
  >"$data/log" 2>&1 || status=$?

# Stop recording cleanly so the QuickTime movie is finalized.
kill -INT "$recorder"
wait "$recorder" || true
recorder=""

grep -E "error:|Test Case.*(passed|failed)" "$data/log" || true
if [ $status -ne 0 ]; then
  tail -n 40 "$data/log"
  exit $status
fi

read -r trim_start trim_end < <(node -e '
  const m = JSON.parse(require("fs").readFileSync(process.argv[1], "utf8"));
  const base = Number(process.argv[2]);
  // Add a tiny lead-in offset so the app is completely settled past launch fade.
  const start = Math.max(0, m.start - base + 0.15);
  const end = Math.max(start + 1, m.end - base);
  console.log(`${start.toFixed(3)} ${end.toFixed(3)}`);
' "$marks" "$rec_start")

mkdir -p "$(dirname "$OUT")"

# Encode trimmed video at exact 2x speed into an animated GIF using native AVFoundation + ImageIO.
swift - "$raw_mov" "$OUT" "$trim_start" "$trim_end" "$SHEET" <<'SWIFT'
import AVFoundation
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let args = CommandLine.arguments
let inURL = URL(fileURLWithPath: args[1])
let outURL = URL(fileURLWithPath: args[2])
let trimStart = Double(args[3])!
let trimEnd = Double(args[4])!
let sheetPath = args.count > 5 ? args[5] : ""

let speed = 2.0
let gifDelay = 0.08 // 80ms = 12.5 fps (exact GIF centisecond multiple)
let sourceStep = gifDelay * speed // 0.16s per frame -> exact 2.0x playback speed
let finalHold = 2.6 // hold the ending panel so viewers can read it before looping
let targetWidth = 336

let asset = AVURLAsset(url: inURL)
let generator = AVAssetImageGenerator(asset: asset)
generator.appliesPreferredTrackTransform = true
generator.requestedTimeToleranceBefore = CMTime(seconds: 0.02, preferredTimescale: 600)
generator.requestedTimeToleranceAfter = CMTime(seconds: 0.02, preferredTimescale: 600)

func grabFrame(at seconds: Double) -> CGImage? {
    let cm = CMTime(seconds: seconds, preferredTimescale: 600)
    let semaphore = DispatchSemaphore(value: 0)
    var result: CGImage?
    generator.generateCGImageAsynchronously(for: cm) { image, _, _ in
        result = image
        semaphore.signal()
    }
    semaphore.wait()
    return result
}

guard let firstCG = grabFrame(at: trimStart) else {
    fputs("Failed to read first frame\n", stderr)
    exit(1)
}
let targetHeight = Int((Double(firstCG.height) * Double(targetWidth) / Double(firstCG.width)).rounded()) & ~1
generator.maximumSize = CGSize(width: targetWidth, height: targetHeight)

var frames: [(image: CGImage, delay: Double)] = []
var t = trimStart
while t <= trimEnd {
    if let cg = grabFrame(at: t) {
        // Re-render into an exact targetWidth x targetHeight sRGB bitmap so every frame matches.
        let cs = CGColorSpace(name: CGColorSpace.sRGB)!
        let ctx = CGContext(
            data: nil,
            width: targetWidth,
            height: targetHeight,
            bitsPerComponent: 8,
            bytesPerRow: 0,
            space: cs,
            bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        )!
        ctx.interpolationQuality = .high
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: targetWidth, height: targetHeight))
        if let scaled = ctx.makeImage() {
            frames.append((scaled, gifDelay))
        }
    }
    t += sourceStep
}

guard !frames.isEmpty else {
    fputs("No frames extracted!\n", stderr)
    exit(1)
}
frames[frames.count - 1].delay = finalHold

guard let dest = CGImageDestinationCreateWithURL(outURL as CFURL, UTType.gif.identifier as CFString, frames.count, nil) else {
    fputs("Failed to create GIF destination\n", stderr)
    exit(1)
}
let fileProps = [kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFLoopCount: 0]] as CFDictionary
CGImageDestinationSetProperties(dest, fileProps)

for frame in frames {
    let props = [
        kCGImagePropertyGIFDictionary: [
            kCGImagePropertyGIFDelayTime: frame.delay,
            kCGImagePropertyGIFUnclampedDelayTime: frame.delay,
        ]
    ] as CFDictionary
    CGImageDestinationAddImage(dest, frame.image, props)
}

guard CGImageDestinationFinalize(dest) else {
    fputs("Failed to finalize GIF\n", stderr)
    exit(1)
}

let bytes = (try? FileManager.default.attributesOfItem(atPath: outURL.path)[.size] as? Int) ?? 0
let duration = frames.reduce(0.0) { $0 + $1.delay }
print(String(format: "Wrote %@: %dx%d, %d frames, %.1fs (2x of %.1fs), %.2f MB",
             outURL.path, targetWidth, targetHeight, frames.count, duration, trimEnd - trimStart, Double(bytes) / 1_048_576.0))

if !sheetPath.isEmpty {
    let cols = 6
    let sampleCount = min(24, frames.count)
    var indices: [Int] = []
    for i in 0..<sampleCount {
        indices.append(i * (frames.count - 1) / max(1, sampleCount - 1))
    }
    let rows = (indices.count + cols - 1) / cols
    let thumbW = 180
    let thumbH = targetHeight * thumbW / targetWidth
    let cs = CGColorSpace(name: CGColorSpace.sRGB)!
    let ctx = CGContext(
        data: nil,
        width: cols * thumbW,
        height: rows * thumbH,
        bitsPerComponent: 8,
        bytesPerRow: 0,
        space: cs,
        bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
    )!
    ctx.setFillColor(CGColor(red: 0.15, green: 0.15, blue: 0.15, alpha: 1))
    ctx.fill(CGRect(x: 0, y: 0, width: cols * thumbW, height: rows * thumbH))
    for (idx, frameIndex) in indices.enumerated() {
        let col = idx % cols
        let row = idx / cols
        let y = (rows - 1 - row) * thumbH
        ctx.draw(frames[frameIndex].image, in: CGRect(x: col * thumbW, y: y, width: thumbW, height: thumbH))
    }
    if let sheetImg = ctx.makeImage(),
       let sheetDest = CGImageDestinationCreateWithURL(URL(fileURLWithPath: sheetPath) as CFURL, UTType.png.identifier as CFString, 1, nil) {
        CGImageDestinationAddImage(sheetDest, sheetImg, nil)
        CGImageDestinationFinalize(sheetDest)
    }
}
SWIFT
