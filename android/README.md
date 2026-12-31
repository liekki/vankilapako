# Vankilapako for Android

Needs JDK 17 or newer and the Android SDK. On this Mac:

    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
    export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools

- **Build and unit tests:** `./gradlew assembleDebug testDebugUnitTest`
- **Emulator:** `$ANDROID_HOME/emulator/emulator -avd vankilapako`
- **Playthrough:** with the emulator running, `./playthrough.sh` plays the app against a local server on
  port 5055 and saves screenshots to `app/build/screenshots`. Needs Node 24.

`assembleRelease` makes a signed APK if `~/.android/vankilapako-signing.properties` exists, with `storeFile`
and `password` for a key named `vankilapako`; otherwise the APK is unsigned. Back up both that file and the
key: without them, installed apps can't be updated.

## Alpha releases

Every push to `main` that changes `android/` or `shared/` is tested, built and published as a prerelease on
https://github.com/liekki/vankilapako/releases by `.github/workflows/android-alpha.yml`. It can also be started
by hand from the Actions tab. To install one, open the release on the phone, signed in to GitHub, and tap the APK.

The workflow signs with the same key, from the repository secrets `ANDROID_KEYSTORE_BASE64` and
`ANDROID_KEYSTORE_PASSWORD`. Its run number plus one becomes the `versionCode`, so renaming the workflow file,
which restarts the count, would stop new alphas from installing over old ones.

Each run also builds the same version for Google Play and, once that is set up, releases it to internal
testing: see [`store/README.md`](../store/README.md).

## Filament

The compiled materials in `app/src/main/assets/materials` only work with the Filament version they were
made for. After changing that version or a `.mat` file, download the same release from
https://github.com/google/filament/releases and run `MATC=/path/to/matc ./compile-materials.sh`.
