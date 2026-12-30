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

## Dokku setup, once

On the server:

    dokku apps:create vankilapako
    dokku builder:set vankilapako build-dir server
    dokku domains:set vankilapako vankilapako.muhku.net
    dokku storage:ensure-directory vankilapako
    dokku storage:mount vankilapako /var/lib/dokku/data/storage/vankilapako:/data
    dokku ports:set vankilapako http:80:5000

On your computer, from the repository root:

    git remote add dokku dokku@<host>:vankilapako
    git push dokku main

Then, on the server, once DNS points at it and ports 80 and 443 are reachable
from the internet:

    dokku letsencrypt:set vankilapako email YOUR_EMAIL
    dokku letsencrypt:enable vankilapako
    dokku letsencrypt:cron-job --add

Later deploys are just `git push dokku main`.

## Backup

The database holds every player's escape count. Don't copy the live file directly;
this makes a consistent copy inside the storage folder:

    dokku enter vankilapako web node -e \
      "const s=require('node:sqlite');s.backup(new s.DatabaseSync('/data/vankilapako.db'),'/data/backup.db')"

Then copy `/var/lib/dokku/data/storage/vankilapako/backup.db` somewhere else.
