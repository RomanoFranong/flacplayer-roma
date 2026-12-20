# FLAC Player

A local music player for Android with a click-wheel style interface, for people who own their files.
"FLAC Player" is a working name.

![Four of the moving themes](docs/themes.png)

## Features
- Click wheel with haptics, menus, Now Playing and a shuffled Album Wall
- FLAC (up to 24-bit/96 kHz tested) and MP3, with folder browsing
- **Signal Path:** what happens to the audio between the file and your ears, including the Bluetooth codec
- Eight themes, four of which move with the music (Android 13+)
- Cover picker for albums without art
- Downloads from the Internet Archive (live music and netlabels), magnet links and torrent files
- **Album Drop**, a macOS app that sends albums over Wi-Fi and manages the phone's library
- Remote control for the official Spotify app (Premium and your own Client ID needed)

## Status
A personal project, checked mostly on an emulator and one Pixel phone. Not finished: ReplayGain (tags are read,
not applied), bit-perfect USB output, `.m3u` playlists; gapless playback is unverified.
See [progress.md](progress.md) for details and [CLAUDE.md](CLAUDE.md) for the design and scope.

## Build the Android app
Needs Android Studio (or JDK 17+) and the Android SDK with platform 37. Set `ANDROID_HOME`, or open the project
in Android Studio once so it writes `local.properties`.

```bash
./gradlew :app:assembleDebug
```

```bash
./gradlew testDebugUnitTest :core:signalpath:test
```

The APK is in `app/build/outputs/apk/debug/`. Runs on Android 10 (API 29) and later.
The `release` build type is signed with the debug key: add your own signing key before distributing it.

## Build Album Drop (macOS)
Needs the Xcode command line tools.

```bash
mac/build.sh
```

The app appears in `mac/build/`. **The connection to the phone is not encrypted**; use it on a network you trust.

## Layout
| Folder | Contents |
|---|---|
| `app` | Navigation and wiring |
| `ui/wheel`, `ui/screen` | The wheel, screens and themes |
| `core/*` | Library, playback, Signal Path, torrents, Spotify, Mac transfer |
| `mac` | Album Drop |
| `trailer` | Trailer video and the scripts that make it |
| `design` | Icon design for Album Drop (not applied) |
| `probe`, `milestone0` | Early Bluetooth feasibility test |

## Legal
Inspired by click-wheel players; not affiliated with or endorsed by Apple, Spotify or any other company.
Download only music you have the right to. Third-party components are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Licence
[Apache 2.0](LICENSE). Third-party components keep their own licences.
