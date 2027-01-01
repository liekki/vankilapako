# Selliosasto (cell blocks): design

## Purpose

A small group of friends plays the same deck each day and sees how each other's escape went. One player
creates a cell block and shares its code; the others join with it.

Success: on both platforms, a player can create a block, share the code, join with it, see everyone's
status for today, and leave. Everyone in the block who starts the day as a member plays the same cards.

Not included: push notifications, the group's best score in a reminder, removing other members, owners,
join links, history, changing your name without leaving, and being in several blocks.

## Decisions

| Decision | Reason |
|---|---|
| The block shares one deck a day | Results can be compared. Chosen by the owner |
| Someone who has already guessed today finishes their own deck | Joining never gives a second try |
| Block name and join code are separate | Names like H1B are easy to guess |
| No owner; nobody can remove others | Keeps it simple for groups of friends |
| Best streak of the day is the "level" | A failed day ends on a wrong guess, so the last streak is always 0 |
| New requests only; existing ones unchanged | Installed alphas keep working |

## Rules

- A player is in at most one block. A block holds at most 20 players.
- **Name:** 2-8 letters, A-Z and Å, Ä, Ö. The server saves it with a capital first letter and the rest
  small, and it must be unique in the block. The apps normalise to NFC before checking.
- **Block name:** building (A-Z), floor (1-9), wing (A-Z), such as `H1B`, picked at random among unused
  names. After 50 taken picks in a row, floors 10-99 are used. The apps add the word "SELLIOSASTO".
- **Join code:** 6 characters from `23456789BCDFGHJKMNPQRSTVWXZ`, picked with `crypto.randomInt`. There are
  no vowels, so codes don't spell words. Input ignores case, spaces and hyphens.
- **Deck:** the block's deck for a date is dealt when a member first needs it.
  - Joining or creating with no guess made today switches today's game to the block's deck at once.
  - Creating after a guess makes the creator's deck the block's deck for today. Their game goes on where it was.
  - Joining after a guess leaves today's game alone. The shared deck starts the next day.
  - Leaving leaves today's game alone, even if untouched. The next day's deck is the player's own.
- When the last member leaves, the block is deleted, and its name and code become free.

Accepted: whoever plays first, or a second phone in the block, can reveal the cards. A lost or reset phone
becomes a new player, so its old name stays in the block and takes up a place.

## Server

### Data

New tables, created with `CREATE TABLE IF NOT EXISTS`, so the live database needs no other migration:

- `blocks`: id, name (unique), code (unique), created time
- `block_members`: player id (primary key), block id, name, joined time; unique on block and name
- `block_decks`: block id, date, deck id; primary key on block and date

The store's `#game` uses the block's deck when a member's game is dealt. Joining, creating and leaving each
run in one immediate transaction, so simultaneous joins can't exceed the limit or share a name.

### API

All need the player's token.

| Request | Answer |
|---|---|
| `GET /v1/block` | `{ "block": Block or null }` |
| `GET /v1/blocks/{code}` | `{ "name": "H1B" }`, to show before asking for a name |
| `POST /v1/blocks` with `{ "name" }` | 201 `{ "block": Block }` |
| `POST /v1/blocks/join` with `{ "code", "name" }` | `{ "block": Block }` |
| `POST /v1/block/leave` | `{ "block": null }`, also when not in a block |

A Block is:

    {
      "name": "H1B",
      "code": "K7M4XP",
      "goal": 10,
      "members": [
        { "name": "Aino", "you": true, "status": "out", "bestStreak": 7 },
        { "name": "Väinö", "you": false, "status": "not_started", "bestStreak": 0 }
      ]
    }

- `status` is `not_started`, `playing`, `escaped` or `out`. No game today, or one without guesses, is
  `not_started`. `bestStreak` is the highest streak among today's guesses.
- You come first, then the others in the order they joined.
- Reading a block never deals anyone a deck, and no answer contains cards or player ids.

Errors are `{ "error" }`: 400 `invalid_request`, 404 `unknown_code`, 409 `name_taken`, `block_full` or
`already_in_block`. Joining the block you are already in returns it unchanged, so a repeated request after a
lost answer is safe. The code check also answers `block_full`.

Code checks and joins share an extra limit of 30 per IP address, refilling one a minute, because new players
are free to create.

## Apps

### Units, mirrored on both platforms

- **BlockApi**: the five requests and their errors. Separate from `Api`, implemented by the same client.
- **BlockModel**: the block, the dialog's step and errors. No UI dependency. Reads the token from TokenStore.
- **BlockDialog**: the views.

GameModel stays as it is. After joining or creating, the app calls `GameModel.refresh()`.

BlockModel fetches the block after the game has loaded, when the app returns to the foreground, when the
date or player changes, and when the dialog opens. Until the first answer the button is hidden. A server
without these requests answers 404, which also hides it, so the apps work before the server is updated.

### Button

Under the streak panel on the left, and in the same place on the ending screen. It reads "Liity
selliosastoon" or "SELLIOSASTO H1B". It works in `ready` and `finished`; at other times taps do nothing, but
its look doesn't change, so it doesn't flicker on every guess. It isn't shown during the intro.

### Dialog

    choose -> code -> name -> block
       +---- create ---^

- **choose/code:** one view: "Liity koodilla" with the code field and "Jatka", then "tai" and "Perusta oma
  selliosasto".
- **name:** the block's name when joining, "Mikä on nimesi?", the field and "Valmis", which is disabled
  until the name is valid. If the name is taken, the text stays in the field.
- **block:** the title, the list of cell mates, the code, "Jaa koodi" and "Sulje". The list scrolls; the code stays visible at the bottom.
- **settings:** "Asetukset", from a gear in the corner: "Poistu selliosastosta", which asks "Haluatko varmasti
  poistua?" first, and on Android the privacy policy and "Poista tietoni". On Android the gear is also in the
  choose view.
- "Sulje" and the Android back button close it. Nothing is lost if a request fails: it shows "Ei yhteyttä"
  and the same button tries again. While a request runs, buttons are disabled.
- `already_in_block` fetches and shows the current block.
- The keyboard must not move or resize the 3D scene, or cover the field.
- Sharing uses the system share menu: `ShareLink` on iOS, `ACTION_SEND` on Android.
- Panels, fonts and colours follow the existing style. Screen readers read each cell mate as one item, and
  errors are announced.

### Text

| Moment | Finnish |
|---|---|
| Button, not in a block | Liity selliosastoon |
| Button and title | SELLIOSASTO H1B |
| Join | Liity koodilla |
| Continue / done / close | Jatka / Valmis / Sulje |
| Or | tai |
| Create | Perusta oma selliosasto |
| Name | Mikä on nimesi? |
| Name hint | 2–8 kirjainta |
| You, after your name | (sinä) |
| Not tried | Ei ole vielä yrittänyt |
| Started | Pako kesken, paras putki 4/10 |
| Failed | Jäi kiinni tasolla 7 |
| Escaped | Karkasi! |
| Code | Liittymiskoodi |
| Share | Jaa koodi |
| Shared message | Liity selliosastooni H1B Vankilapako-pelissä! Koodi: K7M4XP |
| Settings | Asetukset |
| Leave | Poistu selliosastosta |
| Confirm leaving | Haluatko varmasti poistua? |
| Confirm / cancel | Poistu / Peruuta |
| Wrong code | Koodilla ei löydy selliosastoa |
| Name taken | Nimi on jo käytössä |
| Block full | Selliosasto on täynnä |

## Testing

- **Server:** same deck for members, next day too; joining before and after a guess; leaving; every status and
  best streak; unfinished games becoming `not_started` at midnight; name rules with Å, Ä, Ö; duplicate names in
  another case; the 21st member; repeated joins; deleting an empty block; name and code collisions; limits; no
  cards in any answer; an existing database opening with the new tables.
- **Shared examples:** a block with every status, no block, a code check and each error, decoded by both apps.
- **Apps:** BlockModel's steps and errors, input clean-up, and hiding the button on a 404.
- **On simulator and emulator:** create on one, join from the other, play, check both lists, share and leave.
  The Android check is repeated with a minified build that points at a local server.

## Release

Pushing to `main` deploys the server and publishes an Android alpha at the same time. That order is safe,
because the button stays hidden until the server answers. Nothing is pushed until the owner asks.

Two unmerged branches also change `GameScreen.kt` and `GameView.swift`: `fix-flash-ending-screen-relaunch` and
`jailer-open-hand-card-physics`. The views go in new files to keep conflicts small.
