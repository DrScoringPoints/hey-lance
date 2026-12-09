# Hey Lance

A personal Android voice assistant you sideload on your phone. It listens for a wake phrase, then opens the Grok Bot you pick.

This tree is a **December 2026 rebuild**, directed by Devin and built with Grok Bot. It reconstructs the 1.0.x features from memory after the original source was lost. It is not a line-for-line copy of the October 2026 app.

Package: `com.heylance.app`  
Current version: 2.0.12


## Features

- Background listening with a silent notification
- App wake phrase (default: "hey lance") opens the bot picker
- "Open picker" phrase always opens the picker
- Each bot can have its own editable wake phrases
- Editable bot list: name, description, Grok label, entry type
- Two entry types: open a Grok Bot chat in the Grok Bot app (`ai.x.grok.bot`, plus Accessibility auto-tap), or just open the regular Grok app (`ai.x.grok`). Settings lets you pick the Grok Bot app if auto-detect is wrong
- Voice wakes need a leading "hey" and only open Grok Bot chats; a Grok-app entry can still be opened by tapping it, never by voice (2.0.10)
- If the Accessibility auto-tap service is off or disconnected, the wake still sends the launch, logs `auto-tap NOT RUNNING`, and posts a notification that opens Accessibility settings (2.0.10)
- Saying a bot's phrase (for example "hey lance") opens that bot; "open picker" opens the picker. A bare "hey" is ignored. Skip picker still makes the app wake phrase open your default bot. Wake sensitivity (Low / Normal / High, default Low) sets how strict a match must be
- Pause while locked (mic stays held, recognition pauses until you unlock)
- Optional "only listen when there is sound" gate, plus Low / Normal / High sound-gate sensitivity (separate from wake sensitivity)
- After opening a Grok Bot chat, optionally tap the gray composer dictation mic (on by default; per-bot override). Hey Lance keeps listening while Grok Bot is idle so you can say another bot name to switch, and only releases the mic while dictation is active
- Auto-tap opens the sidebar if needed, scrolls the bot list (with a swipe fallback), clicks the row, and verifies the chat header. If a click does nothing it retries with a gesture tap, once, and never clicks a chat title or profile heading — if you are already in that chat it just starts dictation
- After a reboot or app update, a "Tap to resume listening" notification appears. The microphone service starts when you open the app or tap that notification (Android does not allow a microphone foreground service to start from a boot broadcast).
- Bot-list JSON import and export, so a personal roster can be loaded without baking names into the source
- Share last auto-tap log, for tuning the Grok home-screen tap
- The shared auto-tap log keeps the last 10 heard wakes (attempts). An attempt starts at its "wake start trampoline" line, or at the auto-tap "start v..." line when the wake logged no trampoline. Older attempts are dropped; starting auto-tap no longer wipes earlier wakes, and sharing trims an old long log (2.0.11)
- Stricter wake check: a result with no word confidence never wakes (partial or final), and a result that mixes in "[unk]" or whose word list does not spell the heard text is rejected. The shared log gets a "wake heard accepted/rejected" line for each result that named a wake phrase, showing the heard text, per-word confidence, minConf, the sensitivity threshold and the reason. Rejected lines are not counted as attempts and only the newest 20 are kept (2.0.12)
- Hey Lance stays out of Recents so swiping away background apps will not close it by mistake. Listening keeps running; the persistent notification opens Settings
- No ads, no sign-in, no analytics, and no API tokens in the source

The default roster in this repository is a set of generic example bots (Alpha, Beta, and a Grok app entry). Use **Settings → Import bot list** to load your own JSON.

## Signature change (important)

The original signing key is gone. This rebuild uses a **new** signing key. Android will not install it over the old (pre-2.0) Hey Lance app.

Uninstall the old `com.heylance.app` first, then install this APK and grant microphone, notifications, Accessibility (for auto-tap), and background-listening again. 2.0.1 can update a 2.0.0 install that was already signed with this same new key.

## Updates

The latest Hey Lance APK is on the GitHub releases page: https://github.com/DrScoringPoints/hey-lance/releases/latest

Download that one APK and install it over the Hey Lance already on the phone. Do not uninstall first. Any older 2.0 version signed with the current key can install the latest APK directly. There is no chain of older patches.

Android keeps the bot list and settings when the new APK is signed with the same key and has a higher version code.

This does not apply to the original Hey Lance from before 2.0. That app used a different signing key, so it still has to be uninstalled first.

Hey Lance does not check GitHub by itself yet. The update is a manual download and install of the latest release APK.

## Speech model and size

The app bundles `vosk-model-small-en-us-0.15` from Alpha Cephei (about 70 MB unpacked, about 40 MB inside the APK). There is no download step at build time or on first launch, and the app does not use the internet. A release APK is therefore about 80 MB.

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

4. Build a signed release APK:

```bash
./gradlew :app:assembleRelease
```

The APK lands at `app/build/outputs/apk/release/app-release.apk`.

## License

The Hey Lance source is MIT. See `LICENSE`. You can choose a different license later.

The bundled Vosk speech model and library are Apache License 2.0. See `third_party/vosk-model-NOTICE.txt`.
