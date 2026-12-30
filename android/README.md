# Vankilapako for Android

Needs JDK 17 or newer and the Android SDK. On this Mac:

    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
    export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools

- **Build and unit tests:** `./gradlew assembleDebug testDebugUnitTest`
- **Emulator:** `$ANDROID_HOME/emulator/emulator -avd vankilapako`
- **Playthrough:** with the emulator running, `./playthrough.sh` plays the app against a local server on
  port 5055 and saves screenshots to `app/build/screenshots`. Needs Node 24.

`assembleRelease` makes an unsigned APK. Signing for Google Play isn't set up yet.

## Filament

The compiled materials in `app/src/main/assets/materials` only work with the Filament version they were
made for. After changing that version or a `.mat` file, download the same release from
https://github.com/google/filament/releases and run `MATC=/path/to/matc ./compile-materials.sh`.
