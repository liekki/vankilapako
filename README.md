<p align="center">
  <img src="ios/App/Assets.xcassets/AppIcon.appiconset/icon.png" width="112" alt="Vankilapako icon: a pixel-art jailor behind prison bars">
</p>

<h1 align="center">Vankilapako</h1>

*("Prison break.") An overengineered, strictly native, 3D voxel-accelerated, server-authoritative red-or-black card-guessing game for iOS and Android.*

You are in prison. The jailor holds a standard 52-card deck: swipe left for red, right for black.
Ten right in a row and they have to let you go — those are the rules. One deck a day.

<p align="center">
  <img src="images/playthrough.gif" width="360" alt="A 2x playthrough of Vankilapako: zooming in on the jailor holding the last 19 cards of the day, getting three right before a wrong guess resets the streak, then building a five-card streak with sparks, swaying lamp and rising embers before another wrong guess leaves too few cards to reach ten and the jailor turns off the lights">
</p>

- **High-stakes guessing:** one 52-card deck per day, dealt and judged on the server so nobody can peek ahead in the deck. Colour tallies are withheld on purpose — remembering what already came out is the entire skill ceiling.
- **Unnecessary drama:** the longer your streak, the more the cell reacts. The camera creeps closer, sparks fly, the lamp sways, embers rise, the deck trembles and glows, the jailor starts sweating, and lightning strikes before the cell door finally swings open to daylight. One wrong guess kills the mood at once.
- **Cell blocks (*Selliosasto*):** share today's exact deck with up to 20 friends via a 6-character code, so you can compare how close everyone got before inevitably losing on card eight.
- **Peer pressure (Android):** push notifications remind you at 18:00 if a cell mate has already tried today and you haven't, and sound the alarm the moment someone actually breaks out.
- **Strictly native, for no good reason:** two separate native 3D apps — RealityKit on iOS, Filament on Android — rendering the same hand-built voxel corridor and pixel-art cards.

## The odds

Getting ten in a row out of 52 cards is deliberately unfair: about **2.1%** a day guessing at random, or **4.1%** if you count every card perfectly and always bet on whichever colour has more left.

A wrong guess with fewer than ten cards remaining ends the day immediately, because reaching ten is no longer mathematically possible. Most days end in the dark, with the jailor pocketing the rest of the deck. A fresh deck arrives at midnight (`Europe/Helsinki`).

## Development

Needs Node 24 or newer for the server (no runtime dependencies). Debug builds of both apps talk to a local server on port 5055:

```sh
cd server
npm install            # only for type checking
PORT=5055 npm run dev  # http://localhost:5055, SQLite DB in ./vankilapako.db
npm test
npm run typecheck
```

Built with Node, TypeScript and SQLite on the server, Swift, SwiftUI and RealityKit on iOS, and Kotlin, Jetpack Compose and Filament on Android. Platform build, test and simulator instructions live in [`server/README.md`](server/README.md), [`ios/README.md`](ios/README.md) and [`android/README.md`](android/README.md).

| Folder | What's in it |
| --- | --- |
| `server/` | Node server that deals decks, judges every guess, runs cell blocks and sends push notifications |
| `ios/` | Swift, SwiftUI and RealityKit app, plus simulator playthrough and clip scripts |
| `android/` | Kotlin, Jetpack Compose and Filament app |
| `shared/` | Voxel models, card pixel art, font, app icon and shared API examples |
| `docs/specs/` | Design documents and the reasons behind them |
| `store/` | Google Play texts, pictures and form answers, and how to release there |
| `images/` | The playthrough GIF above |

Release builds talk to `https://vankilapako.muhku.net` (set in [`ios/App/Game/ApiClient.swift`](ios/App/Game/ApiClient.swift) and [`android/app/build.gradle.kts`](android/app/build.gradle.kts)). Pushing `server/` to `main` tests and deploys it ([`deploy.yml`](.github/workflows/deploy.yml)); pushing `android/` or `shared/` publishes a signed Android alpha prerelease ([`android-alpha.yml`](.github/workflows/android-alpha.yml)).

### Changing the art

Edit [`shared/tools/build-assets.mjs`](shared/tools/build-assets.mjs), run `node shared/tools/build-assets.mjs`, and rebuild the apps. The app icon comes from [`shared/tools/build-icon.mjs`](shared/tools/build-icon.mjs).

### Recording the clip

With an iOS simulator booted, `./ios/record-clip.sh` plays a scripted mid-deck run against a local server (with the debug reset button hidden) and encodes it at 2× speed into `images/playthrough.gif`.

## Font

The font is Jersey 10, under the SIL Open Font License ([`shared/fonts/OFL.txt`](shared/fonts/OFL.txt)).
