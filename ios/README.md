# Couchwire for iPhone and iPad

SwiftUI, iOS 18+. No server: the app reads the person's add-ons itself (`CouchwireKit`), keeps their library and
progress on the device (SwiftData; iCloud in M5), and talks to the LG TV directly (its remote API and Free My TV's
channel).

## First time on the Mac

1. Install Xcode (from the App Store) and XcodeGen: `brew install xcodegen`.
2. Put your Apple team id in `ios/Config/Local.xcconfig` (not in git):
   ```
   DEVELOPMENT_TEAM = ABCDE12345
   ```
   It's under Xcode > Settings > Accounts > your team, or developer.apple.com > Account > Membership details.
3. `cd ios && xcodegen && open Couchwire.xcodeproj`
4. Pick your iPhone as the run destination and press Run (⌘R). The first time, the iPhone asks to allow
   Developer Mode (Settings > Privacy & Security), and the app asks for Local Network access: allow it.

After pulling changes: `xcodegen` again (new files join the project), then Run.

## Without Xcode every week: SideStore

A free Apple account's builds stop opening after 7 days. SideStore re-signs apps on the iPhone itself, so a
weekly refresh happens on the phone instead of on the Mac.

- Build the app as an unsigned .ipa: `cd ios && ./scripts/build-ipa.sh` (makes `ios/build/Couchwire.ipa`).
- AirDrop it to the iPhone, save it to Files, then SideStore > My Apps > + and pick it.
- SideStore gives it a new bundle id (your team id is added), so it is a separate app from the Xcode one, with its
  own library: in the old copy use Settings > "Back up to a file", then "Restore from a file" on the new copy's
  welcome page.
- Free account: at most 3 sideloaded apps at once (SideStore counts as one) and 10 app IDs at a time, each held for
  7 days. Couchwire takes two (the app and its Live Activity extension); SideStore takes one.

## Checks

- `cd ios/CouchwireKit && swift test` runs the package's tests on the Mac (decoding, URLs, which episode Play picks).
- `cd ios/CouchwireKit && swift run couchwire-tv 192.168.1.34` logs in to the TV over SSH from the Mac, with the
  same code the phone uses to install the TV app (needs the TV in LG Developer Mode). Add
  `--install ../../tv/Couchwire-webos.ipk` to install it too.
- Build errors: copy them from Xcode's Issue navigator (⌘5) and paste them to Claude.

## Layout

| Path | What |
| --- | --- |
| `CouchwireKit/Sources/CouchwireTVSetup` | Installing the TV app on an LG TV over SSH (Developer Mode): the TV's key, the install. `couchwire-tv` tries it from the Mac |
| `CouchwireKit/` | The add-on engine (Stremio's protocol), stream picking, subtitles, the Stremio import, the models; `PiClient` only to carry the TV's wake addresses over from the Pi |
| `Couchwire/App/` | The app, the setup-or-app switch, the tabs |
| `Couchwire/Model/` | `AppModel`, `ContentService` (what the screens ask for), `LocalStore` (SwiftData), `TVConnection` (the TV), `Playback`, the Live Activity |
| `Couchwire/Views/` | Home, Search, Library, TV, the title page, sources, Now Playing, setup (add-ons, the TV) and settings |
| `Widgets/`, `Shared/` | The Live Activity (Lock Screen and Dynamic Island) |
| `project.yml` | The Xcode project, for XcodeGen |
