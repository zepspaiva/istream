# Couchwire for Android

The phone app for an Android tablet or phone: Kotlin and Jetpack Compose. It does what the iPhone app does and
talks to the same TV app (`tv/`) in the same way, so the iPhone and the tablet each pair with the TV and control it
on their own. The plan: https://claude.ai/artifact/4QFcURmQQCVnGSv8D2vrw1

## First time on the Mac

1. Install Android Studio (it brings the Android SDK, `adb` and a JDK).
2. Open the `android/` folder in Android Studio (File › Open). Let it sync; if it asks to install the Android 37.2
   SDK platform, say yes. It writes `local.properties` (not in git) with the SDK's path.
3. On the tablet: Settings › About tablet, tap "Build number" seven times, then Settings › System › Developer options
   › USB debugging on. Plug it in and accept "Allow USB debugging" (tick "Always allow from this computer").
4. `adb devices` lists the tablet as `device`. (`adb` is in `~/Library/Android/sdk/platform-tools`.)

## Every time

```
cd ~/Documents/istream && git pull
cd android && ./gradlew installRelease
```

Then open Couchwire on the tablet. `installRelease` is the optimised build (R8), much smoother than the debug
build; it's signed with the Mac's debug key, so it and `installDebug` replace each other and keep the app's data.
Use `installDebug` (or Run in Android Studio) when debugging. Either stays installed until it's uninstalled.

Without the cable: Developer options › Wireless debugging › "Pair device with pairing code", then on the Mac
`adb pair <ip>:<port>` and `adb connect <ip>:<port>`; `./gradlew installDebug` then works over Wi-Fi.

Logs: `adb logcat -s Couchwire`. Build errors: copy them from Android Studio's Build window and paste them to Claude.

Keep `~/.android/debug.keystore` on the Mac: builds are signed with it, and a build signed with another key can't
install over the old one (uninstalling deletes the app's data).

## House (experiment, branch `claude/project-thread-9gq2b7`)

The House tab shows the cards set up in Settings › Home Assistant: Alexa routines from the person's own Home Assistant
(its Alexa Devices integration, `core/.../house/HomeAssistant.kt`) and their own routines that send an Echo a text
command, each with a label, a group and a size (full width or a third). One tap runs one. Settings › Home Assistant takes
the address (`http://192.168.1.35:8123`) and a long-lived access token (Home Assistant › your profile › Security); both
stay in the app's private storage and are never in git.

## Checks

- `./gradlew :core:test` runs the add-on engine's tests on any JVM (no device).
- `./gradlew :app:assembleDebug :app:lintDebug` builds the app and lints it.

## Layout

| Path | What |
| --- | --- |
| `core/` | Plain Kotlin, no Android: the add-on engine (Stremio's protocol), stream picking, subtitles, the TV's messages, Wake-on-LAN, the backup format |
| `app/` | The Android app (`com.zeeh.couchwire`): screens, storage, the TV connection's lifecycle |
| `gradle/libs.versions.toml` | Every library and plugin version |

The add-on engine and stream picking were ported from the iPhone app's, which came from Nuvio Web (AGPL-3.0): the
same open licence question applies here before this app is shared with anyone.
