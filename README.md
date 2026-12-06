# Hey Lance

A personal Android voice assistant you sideload on your phone. It listens for a wake phrase, then opens the Grok Bot you pick.

This tree is a **December 2026 rebuild**, directed by Devin and built with Grok Bot. It reconstructs the 1.0.x features from memory after the original source was lost. It is not a line-for-line copy of the October 2026 app.

Package: `com.heylance.app`  
Current version: 2.0.1

## Features

- Background listening with a silent notification
- App wake phrase (default: "hey lance") opens the bot picker
- "Open picker" phrase always opens the picker
- Each bot can have its own editable wake phrases
- Editable bot list: name, description, Grok label, entry type
- Two entry types: open a Grok Bot chat (with Accessibility auto-tap), or just open the Grok app (`ai.x.grok`)
- Skip picker: the app wake phrase opens your default bot instead
- Pause while locked (mic stays held, recognition pauses until you unlock)
- Optional "only listen when there is sound" gate, plus Low / Normal / High sensitivity
- After a reboot or app update, a "Tap to resume listening" notification appears. The microphone service starts when you open the app or tap that notification (Android does not allow a microphone foreground service to start from a boot broadcast).
- Bot-list JSON import and export, so a personal roster can be loaded without baking names into the source
- Share last auto-tap log, for tuning the Grok home-screen tap
- No ads, no sign-in, no analytics, and no API tokens in the source

The default roster in this repository is a set of generic example bots (Alpha, Beta, and a Grok app entry). Use **Settings → Import bot list** to load your own JSON.

## Signature change (important)

The original signing key is gone. This rebuild uses a **new** signing key. Android will not install it over the old (pre-2.0) Hey Lance app.

Uninstall the old `com.heylance.app` first, then install this APK and grant microphone, notifications, Accessibility (for auto-tap), and background-listening again. 2.0.1 can update a 2.0.0 install that was already signed with this same new key.

## Speech model and size

The app uses `vosk-model-small-en-us-0.15` from Alpha Cephei (about 70 MB unpacked, about 40 MB inside the APK). The unpacked model is not stored in this GitHub tree (it is over the size a `push_files` upload can reliably carry). The first Gradle build downloads the official zip (about 40 MB) from [Alpha Cephei](https://alphacephei.com/vosk/models) into `app/src/main/assets/vosk-model-small-en-us/`. After that, the app itself does not use the internet. A release APK is about 80 MB.

You can also fetch it yourself:

```bash
curl -L --fail -o vosk-model-small-en-us-0.15.zip   https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip
unzip -o vosk-model-small-en-us-0.15.zip -d app/src/main/assets
mv app/src/main/assets/vosk-model-small-en-us-0.15 app/src/main/assets/vosk-model-small-en-us
```

The model and the `vosk-android` library are licensed under the Apache License 2.0. See `third_party/vosk-model-NOTICE.txt`, [the Apache 2.0 text](https://www.apache.org/licenses/LICENSE-2.0), and [Vosk models](https://alphacephei.com/vosk/models).

The editor warns when a wake phrase uses a word outside this model's vocabulary. Prefer everyday in-vocab aliases (for example "hey sen pie" instead of "hey senpai").

## Build

You need JDK 17 and the Android SDK (platform 36 and build-tools 36).

1. Copy `keystore.properties.example` to `keystore.properties`, or point `heyLance.keystoreProps` in `local.properties` at a properties file with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
2. Create your own upload keystore, for example:

```bash
keytool -genkeypair -keystore /path/to/your-release.jks -alias heylance \
  -keyalg RSA -keysize 2048 -validity 10950 -storetype PKCS12 \
  -dname "CN=Hey Lance, O=Hey Lance, C=US"
```

3. In `local.properties`:

```
sdk.dir=/path/to/android-sdk
heyLance.keystoreProps=/path/to/keystore.properties
```

4. If `./gradlew` is missing `gradle/wrapper/gradle-wrapper.jar` (that JAR is binary and could not be uploaded with the text-only `push_files` API), generate the wrapper with a local Gradle install:

```bash
gradle wrapper --gradle-version 8.11.1
```

5. Build a signed release APK. The first build also downloads the Vosk model:

```bash
./gradlew :app:assembleRelease
```

The APK lands at `app/build/outputs/apk/release/app-release.apk`.

Launcher PNG fallbacks and the `docs/hey-lance-main.png` screenshot were also left out of this GitHub tree for the same binary-upload limit. minSdk is 26, so the adaptive XML launcher icons are enough to build and run.

## License

The Hey Lance source is MIT. See `LICENSE`. You can choose a different license later.

The Vosk speech model and library are Apache License 2.0. See `third_party/vosk-model-NOTICE.txt`.
