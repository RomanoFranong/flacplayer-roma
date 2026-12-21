# FLAC Player

A local music player for Android with a click-wheel style interface, for people who own their files.
"FLAC Player" is a working name.

![Four of the moving themes](docs/themes.png)

## Features
- Click wheel with haptics, menus, Now Playing and a shuffled Album Wall
- FLAC (up to 24-bit/96 kHz tested) and MP3, with folder browsing
- **Signal Path:** what happens to the audio between the file and your ears, including the Bluetooth codec
- Eight themes, four of which move with the music (Android 13+)
- Parametric equalizer with presets (imports AutoEQ-style text)
- Casting to a TV with Google Cast built in (the file is sent unchanged, unencrypted, over your network)
- Cover picker for albums without art
- Downloads from the Internet Archive (live music and netlabels), magnet links and torrent files
- **Album Drop**, a desktop app for macOS, Windows and Linux that sends albums over Wi-Fi and manages the phone's library (Get Music → Connect to PC)
- Remote control for the official Spotify app (Premium and your own Client ID needed)

## Status
A personal project, checked mostly on an emulator and one Pixel phone. Not finished: ReplayGain (tags are read,
not applied), bit-perfect USB output, `.m3u` playlists; gapless playback is unverified.
See [progress.md](progress.md) for details and [CLAUDE.md](CLAUDE.md) for the design and scope.

## Install
Download `FLAC-Player-vX.Y.Z.apk` from the [Releases page](https://github.com/RomanoFranong/flacplayer-roma/releases),
open it on your phone (Android 10 or later) and allow installs from your browser or file manager when asked.
Each release lists a SHA-256 checksum file next to the APK. Updates install over the previous release because
every release is signed with the same key.

The same release page has **Album Drop** for macOS, Windows and Linux. Open it on your computer, then on the phone
choose Get Music → Connect to PC.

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

## Make a release
CI (`.github/workflows/ci.yml`) runs the tests and a debug build on every push and pull request.
Pushing a tag such as `v1.0.0` builds the signed APK and the macOS, Windows and Linux builds of Album Drop, and
publishes them together on one Releases page entry (`.github/workflows/release.yml`).

One-time setup: create a signing key and store it as repository secrets (Settings → Secrets and variables → Actions).
Keep the key file and its passwords somewhere safe: losing them means users cannot update.

```bash
keytool -genkeypair -keystore release.jks -alias flacplayer -keyalg RSA -keysize 4096 -validity 10000
base64 -i release.jks | pbcopy   # paste as RELEASE_KEYSTORE_BASE64
```
Secrets: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

Each release: raise `versionCode` and `versionName` in `app/build.gradle.kts`, commit, then
```bash
git tag v1.0.0 && git push origin v1.0.0
```
The tag must match `versionName`. To build a signed APK locally, export the four `RELEASE_*` variables
(with `RELEASE_KEYSTORE_FILE` pointing at the key file) and run `./gradlew :app:assembleRelease`; without them the
release build falls back to the debug key.

## Build Album Drop (macOS)
Needs the Xcode command line tools.

```bash
mac/build.sh
```

The app appears in `mac/build/`. **The connection to the phone is not encrypted**; use it on a network you trust.

## Build Album Drop (Windows)
Needs the .NET 8 SDK. See [windows/README.md](windows/README.md).

```powershell
dotnet build windows/AlbumDrop.csproj -c Release
```

## Build Album Drop (Linux)
Built with Avalonia; see [linux/README.md](linux/README.md).

## Layout
| Folder | Contents |
|---|---|
| `app` | Navigation and wiring |
| `ui/wheel`, `ui/screen` | The wheel, screens and themes |
| `core/*` | Library, playback, Signal Path, torrents, Spotify, desktop transfer |
| `mac`, `windows`, `linux`, `shared` | Album Drop for each system (`shared` holds the code Windows and Linux have in common) |
| `trailer` | Trailer video and the scripts that make it |
| `design` | Album Drop's icon and the script that draws it |
| `probe`, `milestone0` | Early Bluetooth feasibility test |

## Legal
Inspired by click-wheel players; not affiliated with or endorsed by Apple, Spotify or any other company.
Download only music you have the right to. Third-party components are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Licence
[Apache 2.0](LICENSE). Third-party components keep their own licences.
