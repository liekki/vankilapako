# Google Play

Everything the Play Console asks for. The game itself is described in the main README.

## The signing key, done once

Google was given a copy of the existing key, so that phones with a GitHub alpha can update from Play. It was done before
the first upload, on the first release's page: **Internal testing → Create new release → Change app signing key →
Provide a copy of your app signing key**. The same key signs the uploads. Its SHA-256 is `CERT_SHA256` in
`.github/workflows/android-alpha.yml`. It can't be changed after an open testing or production release.

## Every release

1. Push to `main`. The **Android alpha** workflow releases the new version to internal testing.
2. To take it further, run the **Google Play release** workflow from the Actions tab and choose closed testing or
   production. It takes the newest version in internal testing, unless you give a version code.

While Google is reviewing earlier changes, both stop with an error instead of restarting the review. Run them again
when it is over. Until the app has been published once, Google may only take drafts: the run then says so, and the
release is rolled out in the Play Console. Closed testing means the track the Play Console made, not one you added.

To upload by hand instead, take the artifact `google-play` from an Android alpha run.

New personal developer accounts need a closed test with at least 12 testers, opted in for 14 days in a row, before
they can apply for production.

## Automatic publishing, set up once

GitHub signs in to Google without a stored key: Google trusts this repository's `main` branch to act as a service
account that can only release this app.

1. Open https://shell.cloud.google.com as the owner of the Google Cloud project `vankilapako` (the Firebase one) and run:

       P=vankilapako; N=233915900260; SA=google-play@$P.iam.gserviceaccount.com
       gcloud services enable androidpublisher.googleapis.com iamcredentials.googleapis.com sts.googleapis.com --project=$P
       gcloud iam service-accounts create google-play --display-name="Google Play releases" --project=$P
       gcloud iam workload-identity-pools create github --location=global --project=$P
       gcloud iam workload-identity-pools providers create-oidc vankilapako --location=global --project=$P \
         --workload-identity-pool=github --issuer-uri=https://token.actions.githubusercontent.com \
         --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
         --attribute-condition="assertion.repository_id == '1518732907' && assertion.ref == 'refs/heads/main'"
       gcloud iam service-accounts add-iam-policy-binding $SA --project=$P --role=roles/iam.workloadIdentityUser \
         --member="principalSet://iam.googleapis.com/projects/$N/locations/global/workloadIdentityPools/github/attribute.repository_id/1518732907"

2. In the Play Console, under **Users and permissions**, invite `google-play@vankilapako.iam.gserviceaccount.com`. Give it
   permissions for Vankilapako only: view app information, release to testing tracks, and release to production.
3. In this repository, set the variables that turn publishing on:

       gh variable set PLAY_IDENTITY_PROVIDER --body projects/233915900260/locations/global/workloadIdentityPools/github/providers/vankilapako
       gh variable set PLAY_SERVICE_ACCOUNT --body google-play@vankilapako.iam.gserviceaccount.com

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
