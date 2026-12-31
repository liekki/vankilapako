# Vankilapako server

Deals each player a deck per day and judges every guess. Needs Node 24 or newer;
there are no runtime dependencies.

    npm install          # only for type checking
    npm test
    npm run typecheck
    npm run dev          # http://localhost:5000, data in ./vankilapako.db

On macOS, AirPlay Receiver may already use port 5000. Use `PORT=5055 npm run dev`;
debug builds of both apps expect port 5055.

`TEST_DECK="QH 2S 10D"` deals those cards to everyone, which makes it easy to
reach either ending. It is refused when `NODE_ENV=production`.

After an intended API change, run `npm run update-examples` and then both apps'
tests.

## Notifications

The server sends push notifications to Android phones through Firebase Cloud Messaging, and to iPhones through
Apple Push Notification service (APNs): a reminder at 18:00
Helsinki time to those who haven't tried today when a cell mate has, and news of escapes. `FCM_SERVICE_ACCOUNT_BASE64` holds the base64 of the JSON of a service account key
from the Firebase console (Project settings, Service accounts). Without it Android phones get nothing. To set it, from the
folder with the downloaded key:

    ssh -p <port> dokku@<host> config:set vankilapako FCM_SERVICE_ACCOUNT_BASE64=$(base64 < key.json | tr -d '\n')

iPhones need a key for APNs, created at developer.apple.com under Certificates, Identifiers & Profiles, Keys. Its
`.p8` file can be downloaded only once. Choose the production environment, or both, because TestFlight uses
production. Without all three values iPhones get nothing. To set them, from the folder with the key:

    ssh -p <port> dokku@<host> config:set vankilapako APNS_KEY_ID=<key id> APNS_TEAM_ID=<team id> \
      APNS_KEY_BASE64=$(base64 < AuthKey_<key id>.p8 | tr -d '\n')

`FCM_URL` and `APNS_URL` point to stand-ins for Google's and Apple's servers, and are refused in production. Debug
builds of the iOS app need `APNS_URL=https://api.sandbox.push.apple.com`, Apple's own test service.

## Privacy pages and deletion

`/tietosuoja` and `/privacy` hold the privacy policy, and `/poista-tiedot` and `/delete-data` tell how to have data
deleted. Google Play links to them. They show a contact from the settings, and are missing (404) without it:

    ssh -p <port> dokku@<host> config:set --encoded vankilapako \
      CONTACT_NAME=$(printf %s "<name>" | base64) CONTACT_EMAIL=$(printf %s "<email>" | base64)

They are sent as base64, because a space in the name would otherwise be lost on the way.

Players delete themselves in the Android app (`DELETE /v1/player`). For a request by email, on the server:

    dokku enter vankilapako web node src/delete-player.ts <join code> <name>

## Deploying

The server runs as the Dokku app `vankilapako` at https://vankilapako.muhku.net.
Pushing a change in `server/` to `main` on GitHub tests and deploys it
(`.github/workflows/deploy.yml`). The server's SSH address, port and host key are in
the repository secrets `DOKKU_HOST` and `DOKKU_KNOWN_HOSTS`.

To deploy by hand, add the remote once per clone, then push:

    git remote add dokku ssh://dokku@<host>:<port>/vankilapako
    git push dokku main

## Dokku setup, once

Already done; kept for rebuilding the app from scratch. On your computer:

    alias dokku-host='ssh -p <port> dokku@<host>'
    dokku-host apps:create vankilapako
    dokku-host builder:set vankilapako build-dir server
    dokku-host domains:set vankilapako vankilapako.muhku.net
    dokku-host storage:ensure-directory vankilapako
    dokku-host storage:mount vankilapako /var/lib/dokku/data/storage/vankilapako:/data
    dokku-host ports:set vankilapako http:80:5000

The host's `auto-https` plugin gets a Let's Encrypt certificate after the first
deploy.

## Backup

The database holds every player's escape count. Don't copy the live file directly;
this makes a consistent copy inside the storage folder:

    dokku enter vankilapako web node -e \
      "const s=require('node:sqlite');s.backup(new s.DatabaseSync('/data/vankilapako.db'),'/data/backup.db')"

Then copy `/var/lib/dokku/data/storage/vankilapako/backup.db` somewhere else.
