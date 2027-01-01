# Vankilapako: version 1 design

## Purpose

A very simple, native iOS and Android game in Finnish about breaking out of
prison. A jailor holds a deck of cards. The player swipes to guess whether the
next card is red or black. Ten correct guesses in a row means freedom. One deck
per day; when too few cards are left to make ten, the player waits for tomorrow.

Success for v1: both apps play a full day against the server, on simulator and
emulator, with the voxel scene, all Finnish text and both endings.

Not in v1: sound, notifications, other languages, cell blocks (shared decks for
friend groups), accounts, leaderboards, store listings.

Cell blocks are designed in `2026-12-31-selliosasto-design.md`. Notifications are designed in
`2026-12-31-ilmoitukset-design.md`.

## Decisions

| Decision | Reason |
|---|---|
| Two separate native apps | The owner wants strictly native apps |
| Server judges every guess | Players can't look ahead in the deck |
| A different deck per player | A second phone can't be used to reveal the cards |
| Decks stored separately from players | Cell blocks can share a deck later |
| Node app on Dokku, with SQLite | Runs on the owner's server; no separate database service |
| RealityKit on iOS, Filament on Android | SceneKit is deprecated; Filament is a maintained native 3D engine |
| Streak goal of 10 | Deliberately hard: 2.1% per day guessing at random, 4.1% with perfect play. One server constant |

## Game rules

- A deck has 52 cards, 26 red and 26 black, no jokers.
- A correct guess adds 1 to the streak. A wrong guess sets it to 0. Either way
  the card is used up.
- A game is `playing`, `escaped` or `out`.
  - Streak reaches 10: `escaped`, and total escapes goes up by 1. This wins over
    `out` if it happens on the last card.
  - A wrong guess with fewer than 10 cards left: `out`, because 10 in a row is no
    longer possible. (Changed 2026-12-31; play used to continue to the last card.)
- `escaped` and `out` lock the game until the next day.
- A day is a calendar date in `Europe/Helsinki`. At midnight an unfinished game
  ends and the next one starts with a new deck and streak 0.

These rules exist only on the server. The apps display server state.

## Repository

    server/    Node 24, TypeScript
    ios/       Swift, SwiftUI, RealityKit; iOS 18+
    android/   Kotlin, Compose, Filament; Android 8+ (API 26)
    shared/    voxel models, palette, card pixel art, example API responses

App ID: `net.muhku.vankilapako` on Android, `net.muhku.vankilapako.ios` on iPhone. Phones, portrait only.

## Server

### Units

- **rules**: pure functions; game state plus guess gives new state.
- **day**: current Helsinki date and next midnight, from an injected clock.
- **store**: SQLite access and transactions.
- **http**: routes, authentication, validation, rate limits.

### Data

- `players`: id, token hash, escapes, created time
- `decks`: id, date, card order
- `games`: player id, date, deck id, position, streak, status; unique on
  player and date
- `guesses`: player id, date, index, guessed colour, correct, resulting
  streak; unique on player, date and index

Decks are shuffled with cryptographically secure randomness (Fisher-Yates with
`crypto.randomInt`) when a player's game for the day is first needed, then saved.

### API

All bodies are JSON. Every request except player creation and the health check
sends `Authorization: Bearer <token>`.

**`POST /v1/players`** returns `{ "token": "..." }`: 256 random bits. The server
stores only its SHA-256 hash.

**`GET /v1/today`** returns the state, creating today's game if needed:

    {
      "date": "2026-12-30",
      "status": "playing",
      "streak": 3,
      "goal": 10,
      "cardsLeft": 41,
      "nextIndex": 11,
      "lastCard": { "rank": "Q", "suit": "hearts" },
      "escapes": 2,
      "serverTime": "2026-12-30T18:00:00Z",
      "nextDeckAt": "2026-12-30T22:00:00Z"
    }

`lastCard` is null before the first guess.

**`POST /v1/guess`** takes `{ "date", "index", "color": "red" | "black" }` and
returns `{ "card", "correct", "state" }`.

- `index` equals `nextIndex`: the guess is played.
- `index` was already played: the original card and result are returned, even if
  the colour differs. Nothing changes.
- Otherwise 409 with `{ "error", "state" }`, where `error` is `new_day` (date is
  not today), `day_over` (game is finished) or `out_of_sync` (index is ahead).

Date is checked first, then replay, then finished game, then index. Each guess
runs in one immediate SQLite transaction, so simultaneous guesses can't both play.

Other errors: 400 for invalid input, 401 for a missing or unknown token, 429 when
rate limited. No response or log reveals an unplayed card, and tokens are not
logged.

**`GET /healthz`** returns 200 when the database is readable.

Rate limits, held in memory: 60 new players per hour per IP address; 5 requests
per second per player, with bursts of 20. The client IP comes from the
`X-Forwarded-For` value set by Dokku's proxy.

### Deployment

- A Dockerfile in `server/`, with Dokku's build directory set to `server`.
- SQLite file in WAL mode at `/data/vankilapako.db`, on a Dokku persistent
  storage mount.
- Assumed address: `https://vankilapako.muhku.net`, publicly reachable, with a
  certificate from Dokku's Let's Encrypt plugin.
- `server/README.md` covers setup, deployment, and safe database backup using
  SQLite's online backup.
- Nothing is deployed without the owner's go-ahead.

## Apps

### Units, mirrored on both platforms

- **ApiClient**: the three requests and typed errors.
- **TokenStore**: iOS Keychain; Android encrypted with a Keystore key. The
  Android token is excluded from backup because the key doesn't transfer.
- **GameModel**: UI state machine, with no UI or 3D dependency.
- **VoxelLoader**: turns shared models into meshes, skipping hidden faces.
- **Scene**: camera, jailor, cards and animation. Takes commands from GameModel.
- **Overlay**: native text and buttons over the scene.

Release builds use the production address. Debug builds use a local server, and
only debug builds allow unencrypted HTTP.

### UI states

    loading -> intro -> ready -> waiting -> revealing -> ready | escaped | out
                          ^         |
                          +- retry -+

- **loading**: get or create the token, fetch today. Failure shows "Ei yhteyttä"
  and retry.
- **intro**: jailor, then zoom to the hand. Tap skips. A finished day goes
  directly to its ending.
- **ready**: accepts a swipe or button press.
- **waiting**: the card hangs; input is ignored. After a 10-second timeout or
  network failure, the card returns to the deck with "Ei yhteyttä" and retry.
  Retry resends the same date, index and colour. The player can't change the
  guess, because the server may already have played it.
- **revealing**: flip, result, discard, jailor reaction.

If the app is closed while waiting, the next launch fetches the server's state,
so a guess that got through is reflected there.

A 409 replaces local state with the returned state. `new_day` also shows
"Uusi päivä, uusi pakka". A 401 discards the token and registers a new player.
A 429 is treated as a network failure.

The app refetches when it returns to the foreground and when the countdown ends.
The countdown uses `serverTime` to correct for a wrong phone clock.

### Swiping

- Left is red, right is black. The card follows the finger and tilts, and the
  chosen side lights up.
- The card lifts off the deck and follows on a light spring, a little up and down
  too. Its leading edge curls towards the player, and it is then turned over in
  the same direction. Its underside stays blank until the answer arrives. The
  numbers are in `CardMotion`, the same in both apps.
- The guess commits on release past 30% of screen width, or on a fast flick in
  the same direction. Otherwise the card springs back, also when the system interrupts the drag.
- "Punainen" (left) and "Musta" (right) buttons do the same, for accessibility.
- Results vibrate: light for correct, heavy for wrong.

### Scene

- A dim voxel corridor with bars and a warm lamp.
- The jailor is chunky, with a big moustache, cap and key ring. After the zoom
  they stay partly visible at the edge: smug on a wrong guess, sweating at
  streak 7 and above.
- The deck lies on the jailor's open hand, palm up with the fingers towards the
  player. Nothing but the fingertips and thumb rises above the palm, so a dragged
  card has a clear way.
- Cards are thin boxes with pixel-art faces; the one being dragged can bend. The face is only set after the
  server's answer arrives.
- **escaped**: the cell door swings open to daylight.
- **out**: the jailor pockets the deck and the lamp goes off.
- With the system's reduced-motion setting on, camera moves become fades, and the
  dragged card follows the finger exactly and bends less.

#### Excitement

Tension builds with the streak. The levels are in `scene.json` under
`excitement`, one per streak from 0 to 10, so both apps behave alike.

| Streak | Added |
| --- | --- |
| 1 | The camera creeps towards the deck, and further on every level |
| 2 | Sparks when a guess is right |
| 3 | The room darkens and the lamp sways |
| 4 | Embers rise, and there is a short pause before the card turns |
| 5 | The deck trembles |
| 6 | The deck glows |
| 7 | The glow beats faster, and the jailor sweats |
| 8 | Lightning behind the jailor |
| 9 | Lightning close by, more often, and the longest pause before the card |
| 10 | A burst of sparks and lightning before the door opens |

- A wrong guess stops everything at once, and shakes the camera from streak 5.
- Flashes are at least 0.6 s apart, for players sensitive to flashing light.
- With reduced motion on, only the darkening, embers, steady glow and pauses remain.
- Vibration grows stronger with the streak.

Models are JSON: named parts, each with a pivot and a list of coloured boxes on
an integer grid. Colours refer to one shared palette. Animation is in app code.

### Text

| Moment | Finnish |
|---|---|
| Name | Vankilapako |
| Choices | Punainen / Musta |
| Streak | Putki 7/10 |
| Cards left | Kortteja jäljellä 41 |
| Correct | Oikein! |
| Wrong | Väärin! Takaisin alkuun. |
| Escaped | Vapaa! |
| Total escapes | Paot: 3 |
| Out | Kortit eivät enää riitä. Uusi yritys huomenna. |
| Countdown | Uusi pakka 05:12:44 |
| Offline | Ei yhteyttä |
| Retry | Yritä uudelleen |
| Date changed | Uusi päivä, uusi pakka |

Colour tallies are deliberately not shown: remembering the cards is the skill.
Text lives in each platform's normal localisation files. Screen readers announce
the card, the result and the new streak.

## Testing

- **Server:** rules, including a win on the last card; midnight and both daylight
  saving changes; replayed, simultaneous, early and stale guesses; authentication;
  rate limits; no unplayed card in any response; state survives a restart.
- **Shared examples:** server tests check that real responses match the example
  files, and both apps decode those same files in their tests.
- **Apps:** GameModel transitions, retry with an identical guess, 409 and 401
  handling, swipe thresholds, countdown correction, voxel mesh generation.
- **By hand:** a full day in the iOS simulator and Android emulator against a
  local server, covering both endings, connection loss and restart. A test-only
  server setting supplies a fixed deck and is refused in production.

## Known limits

- Reinstalling can create a new player with a new deck and lose the escape count,
  especially on Android. Accepted for v1.
- The game needs a connection for every guess, and stops if the server is down.
- App Store uploads need a newer Xcode than the 16.0 installed now.
- The Android SDK was not found in its usual location and probably needs
  installing before the Android build.
