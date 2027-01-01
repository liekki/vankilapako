# Ilmoitukset (push notifications): design

## Purpose

Remind players at 18:00 when a cell mate has tried to escape today and they haven't, and tell a cell block at once
when somebody escapes. Players without a block get no notifications. (Narrowed by the owner on 2026-12-31.) The
server sends everything as push, because only it knows how the others are doing.

Success: on an Android phone with the app closed, a player who hasn't tried gets the right message at 18:00,
and cell mates get the escape news within moments. Players can turn it off. iPhones work the same way, once
Apple's side is set up.

Not included: choosing the time, separate switches for the two kinds, and notifications scheduled on the phone.

iPhone was added later on 2026-12-31, when the app got a way to TestFlight through a friend's Apple account. It is
built before that account has push, so it is off until one setting is changed.

## Decisions

| Decision | Reason |
|---|---|
| Push for everything | The owner's choice; one mechanism, and 18:00 can mention cell mates |
| Android first, through Firebase Cloud Messaging (FCM) | The only practical push channel on ordinary Android phones |
| The server calls FCM's HTTP API itself | Keeps the server free of runtime dependencies |
| The server writes the texts | They can be changed without a new app |
| Android: data messages, shown by the app | One notification category, silent at night, nothing while the game is open |
| A platform on every push address | It decides which service carries the message |
| iPhone directly through Apple's push service (APNs), not Firebase | No dependencies in the app or the server, and Google isn't involved |
| iPhone: visible messages, shown by iOS | iOS doesn't reliably wake a closed app for data messages |
| iPhone off until `PUSH` in `ios/project.yml` is `YES` | Signing with push fails until the App ID has it, and that mustn't block TestFlight |

## Messages

| When | Title | Text |
|---|---|---|
| 18:00, a cell mate has escaped | Aino on jo vapaa | Karkaatko sinäkin tänään? |
| 18:00, a cell mate leads | Aino johtaa | Paras putki tänään on 7. Vartija odottaa sinua. |
| 18:00, a cell mate has tried | Vartija odottaa | Päivän pakka on jakamatta. Uskallatko yrittää pakoa? |
| A cell mate escapes | Hälytys! Vanki karussa! | Aino karkasi selliosastolta H1B. |

The first 18:00 row that applies is used. A cell mate leads when their best streak today is at least 3. If several have escaped or share the lead, the one who joined the block first is named.

## Rules

- 18:00 is Helsinki time. A player gets at most one reminder a day, and only if they haven't made a guess
  today and a cell mate has.
- Reminders stop when seven days have passed since the last guess, or since notifications were turned on if that
  is later. The next guess starts them again.
- Escape news goes to every other member with notifications on, including those who have finished. It doesn't stop
  after seven days. Repeating a guess never sends it again.
- News sent between 22:00 and 8:00 makes no sound or vibration.
- Messages expire at the next midnight in Helsinki, so an offline phone doesn't get yesterday's.
- Nothing is shown while the game is open. Tapping a notification opens the game. Opening it clears old ones.

## Server

### Data

New table `push_addresses`: player id (primary key), platform (`android` or `ios`), token (unique), created time, date of the
last reminder. A token registered by another player moves to the new one, as after a debug reset.

The live table allows only `android`. SQLite can't change that rule in place, so at startup a table with the old
rule is rebuilt in one transaction, with every row kept.

### API

| Request | Answer |
|---|---|
| `PUT /v1/push` with `{ "platform": "android" or "ios", "token" }` | `{ "on": true }` |
| `DELETE /v1/push` | `{ "on": false }`, also when already off |

Registering again keeps the created time and the last reminder's date. Tokens are at most 4096 characters, so
this request alone accepts a larger body, and they are never logged. An `ios` token must be hexadecimal, because
it becomes part of the address of the request to Apple.

### Units

- **reminders**: pure functions that choose the message, and whether it is due, from the day's facts.
- **fcm**: signs in with the service account, caches the access token, and sends one message to an Android phone.
- **apns**: signs its own token with Apple's key, and sends one message to an iPhone over HTTP/2.
- **push**: finds the recipients and sends to them, a few at a time, each through their platform's sender. An address
  whose platform has no sender is skipped.

Both senders take the same notice: kind, title, text, whether it is quiet, and seconds to live. Each turns it into
its own service's format. What Android phones receive doesn't change.

The clock is checked every 30 seconds. From 18:00 to 21:00, anyone due who hasn't been reminded today is
reminded, so a restart or deploy at 18:00 only delays it. If the first cell mate tries at 19:30, that brings it then. The date is saved before sending: a crash can lose a
reminder but never repeat one. A server that is told to stop, as in a deploy, first finishes sending, for up to 25 seconds.

Escape news is sent after the guess has been saved and answered, so FCM can't slow down or fail a guess. A
temporary failure is tried once more. An address that FCM or Apple reports as gone is deleted.

### Apple's push service

- **Sign-in:** a JSON Web Token signed with ES256, reused for 50 minutes. Apple refuses one older than an hour, and
  also new ones made too often.
- **Connection:** one HTTP/2 connection, opened when needed and again if it breaks. It doesn't keep the server from
  shutting down. Each request has 10 seconds.
- **Message:** `alert` with the title and text, and the default sound unless it is quiet. High priority, the app's
  bundle ID as the topic, and an expiry at the next midnight in Helsinki. A reminder has the collapse ID `reminder`,
  so a new one replaces an old one. Every escape is news of its own.
- **Answers:** 410 means gone. 429, 5xx, a broken connection and an expired sign-in are temporary. Anything else is
  logged with Apple's reason and not repeated. That includes `BadDeviceToken`, which can also mean that the server
  is using the wrong one of Apple's two services, so it must not delete addresses.

### Setup

`FCM_SERVICE_ACCOUNT_BASE64` holds the service account's JSON in base64, set with `dokku config:set`. Without it nothing is sent, and
the server logs that once at startup. `FCM_URL` points to a fake for tests and is refused in production.

`APNS_KEY_BASE64` holds Apple's `.p8` key in base64, `APNS_KEY_ID` its ID and `APNS_TEAM_ID` the team's. If any is
missing or the key can't be used, the server logs that once, without the key, and iPhones get nothing. The game and
Android go on, and a problem with Google's key doesn't stop iPhones either. `APNS_URL` points to a fake, or to
Apple's test service for debug builds, and is refused in production.

## Android

- **PushModel**: whether notifications are off, on or blocked, and registering. No UI or Firebase dependency.
- **PushService**: Firebase's receiver. Shows messages, and registers a replaced token.
- Only `firebase-messaging` is added, without Analytics. The four public Firebase values go in `build.gradle.kts`.
  While they are empty, the app builds and works with the feature hidden.
- One notification category, "Ilmoitukset", and a one-colour icon.

**Permission** is asked for once, and only in a block: when the player has joined or created one and closes the
dialog, or when the ending panel appears. Android 12 and older need no permission, so
notifications turn on then. A player who says no isn't asked again.

**Button** in the ending panel, below the countdown, for players in a block: "Ilmoitukset: päällä" or "Ilmoitukset: pois", with a
checked or empty box at the end. If Android blocks
them, tapping it opens the phone's settings. If turning on or off fails, the button keeps its old state and shows
"Ei yhteyttä". The app registers again at every launch while they are on.

## iPhone

- **PushModel**: the same states and rules as Android's, without UI or system dependencies.
- **ApplePhone**: asks for permission, gets the phone's address from Apple within 10 seconds, and says whether
  notifications are allowed.
- **An app delegate**: receives the address, and shows nothing while the game is open. Old notifications are cleared
  whenever the app becomes active.

**The setting** `PUSH` in `ios/project.yml` is `NO` for now. Then the app is signed without the push entitlement, the
button is hidden and nobody is asked. `YES` turns on all of it. Before that, the App ID must have push enabled.

**Permission** is asked for once, at the same moments as on Android. If iOS already allows notifications, they turn
on without a question. The button looks and works like Android's, including "Ei yhteyttä", and opens the app's
notification settings when iOS blocks them.

**Differences from Android:** the app can't act when Apple changes its address while it is closed, so the new one
reaches the server at the next launch. Debug builds use Apple's test service, whose addresses don't work with the
live server.

## Privacy

Google carries the messages to Android phones and Apple those to iPhones. Each sees their text, including cell
mates' names, and an address for each phone.

## Testing

- **Server:** every message and their order; seven days; finished players; one reminder a day, across restarts;
  18:00 in summer and winter time; quiet hours; expiry; no repeated news; deleted addresses; FCM down or slow;
  an existing database. All against a fake FCM.
- **Server, iPhone:** what is sent to a fake Apple service over HTTP/2, the signature, quiet and collapsing messages,
  each kind of answer, a broken connection, a bad key, a block with both kinds of phone, and an Android-only
  database that is upgraded with its rows kept.
- **App:** PushModel's states, asking once, failures, and a token that changes. The same on both platforms.
- **In the simulator:** builds with `PUSH` both ways, the permission question, the button, and simulated messages
  with the app closed and open.
- **On the emulator, with the real Firebase project:** each message with the app closed, open and restarted; the
  button; the permission question; a minified build.

Real delivery to an iPhone can't be tested before Apple's key exists.

## Needed from the owner

For iPhone, in this order:

1. In the friend's Apple account: enable Push Notifications for the App ID `net.muhku.vankilapako.ios`, and create a key
   for the Apple Push Notifications service. Apple lets the key be downloaded only once.
2. On the server: set the three `APNS_` values.
3. In the app: change `PUSH` to `YES` and upload a new build.

For Android: a free Firebase project with an Android app named `net.muhku.vankilapako`, its four public values, and a service account
key. The key never goes into the repository or the chat. Everything except real delivery can be built before that.
