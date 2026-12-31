# Google Play

Everything the Play Console asks for. The game itself is described in the main README.

## The signing key, done once

Google was given a copy of the existing key, so that phones with a GitHub alpha can update from Play. It was done before
the first upload, on the first release's page: **Internal testing → Create new release → Change app signing key →
Provide a copy of your app signing key**. The same key signs the uploads. Its SHA-256 is `CERT_SHA256` in
`.github/workflows/android-alpha.yml`. It can't be changed after an open testing or production release.

## Every release

1. Push to `main`. When the **Android alpha** workflow is done, download the artifact `google-play` from its run and
   unzip it. Its version code is higher every time, as Play requires.
2. In the Play Console, open the track (**Internal testing**, **Closed testing** or **Production**), create a release
   and upload the `.aab`.

New personal developer accounts need a closed test with at least 12 testers, opted in for 14 days in a row, before
they can apply for production.

## Store listing (Finnish, fi-FI)

- **Name:** Vankilapako
- **Short description:** Punainen vai musta? Arvaa kymmenen korttia oikein putkeen ja karkaa sellistä.
- **Category:** Game, Card
- **Icon:** `icon.png`, made by `shared/tools/build-icon.mjs`
- **Feature graphic:** `feature-graphic.png`, a 1024 × 500 screenshot of `feature-graphic.html`
- **Phone screenshots:** `screenshots/`, from `ORG_GRADLE_PROJECT_hideReset=true ./playthrough.sh escape cellBlock`
- **Full description:**

> Istut vankilassa, ja vartijalla on kädessään korttipakka. Arvaa, onko seuraava kortti punainen vai musta. Kymmenen
> oikein putkeen, ja sinut on pakko päästää vapaaksi. Yksi väärä, ja putki alkaa alusta.
>
> • Yksi pakka päivässä. Kun kortit eivät enää riitä, uusi yritys on vasta huomenna.
> • Mitä pidempi putki, sitä hermostuneempi vartija: kipinät lentävät, lamppu heiluu ja salamat iskevät.
> • Perusta selliosasto ja jaa koodi kavereille. Kaikki pelaavat samalla pakalla, ja näette, kuka pääsi pisimmälle.
> • Halutessasi saat ilmoituksen, kun sellitoveri karkaa.
>
> Ei mainoksia, ei ostoksia, ei panoksia. Peli tarvitsee nettiyhteyden.

## App content

- **Privacy policy:** https://vankilapako.muhku.net/tietosuoja
- **Ads:** no
- **App access:** everything is available without signing in
- **Target age:** 13–15, 16–17, 18 and over. Younger groups would bring in the Families policy.
- **Content rating:** a game. No violence, sex, bad language or drugs. No gambling, real or simulated: nothing is staked
  or won. Players can interact: cell mates see each other's typed names and results, but can't send messages. No
  location sharing, no purchases.
- **Government app, financial features, health features, news app:** no
- **Advertising ID:** not used

## Data safety

- Collects data: **yes**. Encrypted in transit: **yes**. Players can ask for deletion: **yes**,
  https://vankilapako.muhku.net/poista-tiedot
- Nothing is sold or shared. Google delivers the notifications as a service provider.

| Data | Why | Required |
| --- | --- | --- |
| Name (the one typed for a cell block) | App functionality | Optional |
| User IDs (the random player ID) | App functionality, account management | Required |
| App activity, other actions (guesses, escapes) | App functionality | Required |
| Device or other IDs (the notification address) | App functionality | Optional |

All of it is stored, so none is "processed ephemerally".
