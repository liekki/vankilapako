#!/bin/bash
# Archives, signs and uploads the app to TestFlight. Xcode picks the next free build number.
# Settings come from ~/.config/vankilapako/testflight.env (or TESTFLIGHT_ENV), outside the repository:
#   TEAM_ID
#   KEY_ID, ISSUER_ID, KEY_PATH: an App Store Connect API key (.p8) with at least Developer access. Without KEY_ID,
#   the Apple Account signed in to Xcode is used.
# The export is signed manually, so the team's Apple Distribution certificate and its private key must be in the
# keychain, and the "Vankilapako App Store" provisioning profile installed in Xcode. Both expire on 2028-01-01.
set -euo pipefail
cd "$(dirname "$0")"
source "${TESTFLIGHT_ENV:-$HOME/.config/vankilapako/testflight.env}"
: "${TEAM_ID:?}"

AUTH=(-allowProvisioningUpdates)
if [ -n "${KEY_ID:-}" ]; then
  AUTH+=(-authenticationKeyPath "${KEY_PATH:?}" -authenticationKeyID "$KEY_ID" -authenticationKeyIssuerID "${ISSUER_ID:?}")
fi
ARCHIVE=build/Vankilapako.xcarchive

xcodegen -q
rm -rf "$ARCHIVE"
xcodebuild archive -quiet -project Vankilapako.xcodeproj -scheme Vankilapako \
  -destination 'generic/platform=iOS' -archivePath "$ARCHIVE" \
  DEVELOPMENT_TEAM="$TEAM_ID" "${AUTH[@]}"
OPTIONS=build/ExportOptions.plist
cp Support/TestFlight-ExportOptions.plist "$OPTIONS"
plutil -insert teamID -string "$TEAM_ID" "$OPTIONS"
xcodebuild -exportArchive -archivePath "$ARCHIVE" -exportPath build/testflight \
  -exportOptionsPlist "$OPTIONS" "${AUTH[@]}"
