# Vankilapako

A small Finnish prison-break game for iOS and Android. The jailor holds a deck of cards: swipe left
for red, right for black. Ten right in a row and you are free. One deck a day.

| Folder | Contents |
|---|---|
| `server/` | Node server that deals the decks and judges every guess |
| `ios/` | Swift, SwiftUI and RealityKit app |
| `android/` | Kotlin, Compose and Filament app |
| `shared/` | Voxel models, card art, font, icon and example API responses used by both apps |
| `docs/specs/` | The design and the reasons behind it |

Each app's debug build talks to a server on this computer:

    cd server && PORT=5055 npm run dev

Release builds use `https://vankilapako.muhku.net`. The address is set in
`ios/App/Game/ApiClient.swift` and `android/app/build.gradle.kts`.

## Changing the art

Edit `shared/tools/build-assets.mjs`, run `node shared/tools/build-assets.mjs`, and rebuild the apps.
The app icon comes from `shared/tools/build-icon.mjs`.

The font is Jersey 10, under the SIL Open Font License (`shared/fonts/OFL.txt`).
