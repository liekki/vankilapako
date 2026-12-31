# Ilmoitukset (push notifications): design

## Purpose

Remind players at 18:00 when a cell mate has tried to escape today and they haven't, and tell a cell block at once
when somebody escapes. Players without a block get no notifications. (Narrowed by the owner on 2026-12-31.) The
server sends everything as push, because only it knows how the others are doing.

Success: on an Android phone with the app closed, a player who hasn't tried gets the right message at 18:00,
and cell mates get the escape news within moments. Players can turn it off.

Not included: iPhone (the owner has no Apple Developer membership yet), choosing the time, separate switches
for the two kinds, and notifications scheduled on the phone.

## Decisions

| Decision | Reason |
|---|---|
| Push for everything | The owner's choice; one mechanism, and 18:00 can mention cell mates |
| Android first, through Firebase Cloud Messaging (FCM) | The only practical push channel on ordinary Android phones |
| The server calls FCM's HTTP API itself | Keeps the server free of runtime dependencies |
| The server writes the texts | They can be changed without a new app |
| Data messages, shown by the app | One notification category, silent at night, nothing while the game is open |
| A platform on every push address | iPhone can be added without changing the API |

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

New table `push_addresses`: player id (primary key), platform (`android`), token (unique), created time, date of the
last reminder. A token registered by another player moves to the new one, as after a debug reset.

### API

| Request | Answer |
|---|---|
| `PUT /v1/push` with `{ "platform": "android", "token" }` | `{ "on": true }` |
| `DELETE /v1/push` | `{ "on": false }`, also when already off |

Registering again keeps the created time and the last reminder's date. Tokens are at most 4096 characters, so
this request alone accepts a larger body, and they are never logged.

### Units

- **reminders**: pure functions that choose the message, and whether it is due, from the day's facts.
- **fcm**: signs in with the service account, caches the access token, and sends one message.
- **push**: finds the recipients and sends to them, a few at a time.

The clock is checked every 30 seconds. From 18:00 to 21:00, anyone due who hasn't been reminded today is
reminded, so a restart or deploy at 18:00 only delays it. If the first cell mate tries at 19:30, that brings it then. The date is saved before sending: a crash can lose a
reminder but never repeat one. A server that is told to stop, as in a deploy, first finishes sending, for up to 25 seconds.

Escape news is sent after the guess has been saved and answered, so FCM can't slow down or fail a guess. A
temporary failure is tried once more. An address that FCM reports as gone is deleted.

### Setup

`FCM_SERVICE_ACCOUNT_BASE64` holds the service account's JSON in base64, set with `dokku config:set`. Without it nothing is sent, and
the server logs that once at startup. `FCM_URL` points to a fake for tests and is refused in production.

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

## Privacy

Google carries the messages, so it sees their text, including cell mates' names, and an address for each phone.

## Testing

- **Server:** every message and their order; seven days; finished players; one reminder a day, across restarts;
  18:00 in summer and winter time; quiet hours; expiry; no repeated news; deleted addresses; FCM down or slow;
  an existing database. All against a fake FCM.
- **App:** PushModel's states, asking once, failures, and a token that changes.
- **On the emulator, with the real Firebase project:** each message with the app closed, open and restarted; the
  button; the permission question; a minified build.

## Needed from the owner

A free Firebase project with an Android app named `net.muhku.vankilapako`, its four public values, and a service account
key. The key never goes into the repository or the chat. Everything except real delivery can be built before that.
