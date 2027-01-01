# Vankilapako for iOS

Needs Xcode 16 or newer and XcodeGen (`brew install xcodegen`). The Xcode project is generated:

    xcodegen
    open Vankilapako.xcodeproj

- **Unit tests:** the `Vankilapako` scheme.
- **Playthrough:** `./playthrough.sh` plays the app in the simulator against a local server
  and saves screenshots to `build/screenshots`. Needs Node 24.
- **Notifications:** `PUSH=YES ./playthrough.sh` tests the permission question and the button in a build with
  push. `xcrun simctl push` shows a simulated notification.

**TestFlight:** `./testflight.sh` builds a release, signs it and uploads it. The comment at the top of the script says
what it needs.

Push notifications are off until `PUSH` in `project.yml` is `YES`. Before changing it, enable Push Notifications for
the App ID in the Apple Developer account, or signing for a phone fails. The server's keys are described in
[its README](../server/README.md#notifications).

To run on a phone, choose your team under Signing & Capabilities, or set `DEVELOPMENT_TEAM` in
`project.yml` so it survives regenerating. Debug builds look for the server on `localhost`, which on a
phone is the phone itself: use a release build, or change the debug address in `App/Game/ApiClient.swift`.
