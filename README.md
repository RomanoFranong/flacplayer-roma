# FLAC Player

A local music player for Android with a click-wheel style interface, for people who own their files.
"FLAC Player" is a working name.

![Four of the moving themes](docs/themes.png)

**Contents:** [Install](#install) · [First run](#first-run) · [Using the player](#using-the-player) ·
[Getting music onto the phone](#getting-music-onto-the-phone) · [Signal Path](#signal-path) ·
[Settings](#settings-and-extras) · [Spotify](#spotify) · [Troubleshooting](#troubleshooting) ·
[Build from source](#build-from-source) · [Make a release](#make-a-release)

## Features
- Click wheel with haptics, menus, Now Playing and a shuffled Album Wall
- FLAC (up to 24-bit/96 kHz tested) and MP3, with folder browsing
- **Signal Path:** what happens to the audio between the file and your ears, including the Bluetooth codec
- Eight themes, four of which move with the music (Android 13+)
- Parametric equalizer with presets (imports AutoEQ-style text)
- Casting to a TV with Google Cast built in (the file is sent unchanged, unencrypted, over your network)
- Cover picker for albums without art
- Downloads from the Internet Archive (live music and netlabels), magnet links and torrent files
- **Album Drop**, a desktop app for macOS, Windows and Linux that sends albums over Wi-Fi and manages the phone's
  library (Get Music → Connect to PC)
- Remote control for the official Spotify app (Premium and your own Client ID needed)

## Status
A personal project, checked mostly on an emulator and one Pixel phone. Not finished: ReplayGain (tags are read,
not applied), bit-perfect USB output, `.m3u` playlists; gapless playback is unverified.
See [progress.md](progress.md) for details and [CLAUDE.md](CLAUDE.md) for the design and scope.

---

## Install

### The phone app (Android 10 or later)
1. On your phone, open the [Releases page](https://github.com/RomanoFranong/flacplayer-roma/releases) and download
   `FLAC-Player-vX.Y.Z.apk` from the newest release.
2. Open the downloaded file. Android will ask to allow installs from your browser or file manager: allow it for
   this one install.
3. Tap Install, then Open.

Every release is signed with the same key, so a newer APK installs over the older one and keeps your settings.
Each file has a `.sha256` checksum beside it if you want to verify the download. If you installed a debug build
earlier, uninstall it first: it was signed with a different key.

### Album Drop on your computer (optional)
Album Drop sends albums from your computer to the phone over Wi-Fi and shows what is on the phone. Download the
file for your system from the same release page.

| System | File | How to start it |
|---|---|---|
| macOS 14 or later | `Album-Drop-vX.Y.Z-macos.zip` | Unzip, move **Album Drop** to Applications. The app is not notarized: the first time, right-click it, choose **Open**, then **Open** again. |
| Windows 10 or later | `Album-Drop-vX.Y.Z-windows.zip` | Unzip and run `AlbumDrop.exe`. Needs the [.NET 8 Desktop Runtime](https://dotnet.microsoft.com/download/dotnet/8.0) (`winget install Microsoft.DotNet.DesktopRuntime.8`). It is not code-signed: if SmartScreen warns, choose **More info**, then **Run anyway**. |
| Linux, 64-bit | `Album-Drop-vX.Y.Z-linux-x64.tar.gz` | `tar xzf Album-Drop-*.tar.gz && ./AlbumDrop`. Needs a desktop session (X11, or Wayland through XWayland). No .NET install needed. |

---

## First run
1. **Allow access to your music.** The app asks for permission to read audio files, and for notifications (for the
   lock-screen player). Allow both.
2. **Allow local network access** when asked. It is only needed for Connect to PC and Cast to TV.
3. The player scans your phone's music (FLAC and MP3 files that Android already knows about). Watch the count under
   **Settings → Rescan**. After the first scan, new files are picked up each time the app starts.
4. Music in a folder Android does not index (an SD card, a custom folder)? Go to **Settings → Add Folder**, choose
   the folder in the system picker, and it is added to **Library Folders**.

## Using the player
The screen on top is the "LCD"; the wheel below is the controller.

### The wheel
| You do | What happens |
|---|---|
| Slide a finger round the ring | Scrolls the list one step every ~15°. Spin fast to cover long lists. |
| Press the **center** | Select / open the highlighted row |
| Press **MENU** (top) | Go back one level (the Android back gesture does the same) |
| Press **⏮** (left) / **⏭** (right) | Previous / next track. Hold to seek. |
| Press **⏯** (bottom) | Play / pause |
| Swipe on the screen itself | Also scrolls |

Each step gives a small haptic tick and an optional click sound (both can be turned off in Settings). The wheel also
works with a keyboard or D-pad, with the volume keys if you turn on **Volume Keys Scroll**, and with TalkBack.
On tablets, unfolded foldables and in landscape the screen and wheel sit side by side.

### Menus
- **Music:** Playlists (Favourites = rated 4+; Hi-res), Artists, Albums, Songs, Genres, Composers, Folders,
  Album Wall (a 3D shelf of your covers), Missing Covers.
- **Shuffle Songs**, **Now Playing**, **Get Music**, **Spotify**, **Settings**, **Extras**.

### Now Playing
Shows the cover, title, artist, album, progress and "3 of 12". The badge (for example `FLAC 24/96 → AAC`) shows the
file format and where the sound is going; press it to open [Signal Path](#signal-path). Press the center button to
cycle between **scrubbing** (the wheel moves through the track), **rating** and **shuffle**. The notification and lock
screen have the usual controls, and Bluetooth headset buttons work.

### Covers
Albums with no picture are listed under **Music → Missing Covers**. Open one and choose **Choose Cover**: the app
offers up to five pictures from MusicBrainz / Cover Art Archive and Deezer. Only the album and artist names are sent,
and only when you open the picker. Nothing is applied until you pick one, and your music files are never changed.

---

## Getting music onto the phone

### From your computer: Connect to PC
1. Make sure the computer and the phone are on the **same Wi-Fi** network.
2. On the phone: **Get Music → Connect to PC**. Stay on this screen: the phone only listens while it is in front.
   It shows a 6-digit **code** and its **address**.
3. Open **Album Drop** on the computer. The phone appears in the list. If it does not, type the address from the phone
   into **Or address** (for example `192.168.1.20:8787`).
4. Type the code.
5. **Send albums:** drag album folders (or choose **Add folder…** / **Add files…**), then **Send**. FLAC and MP3 files
   go to `Music/<album folder>` on the phone and show up after a moment. Files the phone already has are skipped.
6. **Manage the phone's library:** the library view lists albums and songs with their sizes. Tick what you want gone
   and choose **Delete…**; Android asks you to confirm on the phone as well. Songs in folders you added by hand
   (shown with a lock) cannot be deleted from the computer.

The connection is **not encrypted**; use a network you trust. After 10 wrong codes the phone locks the receiver.

Without a window, Album Drop also works from a terminal (`AlbumDrop --send host[:port] code folder…`, `--list`,
`--delete`). See [windows/README.md](windows/README.md) and [linux/README.md](linux/README.md).

### From the Internet: Get Music
**Get Music** only searches for music shared with permission: the Internet Archive's Live Music Archive and netlabels.
- **Search Internet Archive:** type an artist or show, open a result and choose to download. Files are fetched over
  HTTPS and checked against their checksums.
- **Add Magnet Link / Open Torrent File:** for torrents you supply yourself.
- **Downloads** shows progress. **Wi-Fi Only** (on by default) stops downloads over mobile data. Only FLAC files are
  kept, saved in `Music/FLAC Player/`. Nothing is seeded after a download finishes.

Download only music you have the right to.

### By hand
Copy files to the phone's `Music` folder with a cable or any file manager, then use **Settings → Rescan**.

---

## Signal Path
Open it from the Now Playing badge or **Settings → Signal Path**. It lists each step between the file and your ears
and marks it lossless (✓) or lossy/resampled (⚠):

```
Source     FLAC 24-bit / 96 kHz
Decoder    PCM 24/96                   ✓ lossless
Mixer      resampled → 48 kHz          ⚠ resampled
Bluetooth  AAC · 44.1 kHz              ⚠ lossy
Device     <headphone name>
```
- **Basic level** works with any headphones: name, connection type and the format reaching Android's mixer.
- **Precise level** (Android 13+) also shows the Bluetooth codec, sample rate and bit depth. It needs a one-time
  pairing: open Signal Path, follow the prompt to pair with your headphones, and allow **Nearby devices**.
- Android's mixer resamples anything above 48 kHz, and Bluetooth is lossy. The screen shows the real numbers; it does
  not change codecs. If your headphones use SBC, enable a better codec in Android's Developer options.
- Tested with one AAC headset on a Pixel 9 Pro XL. LDAC, aptX, LE Audio and USB DACs are untested.

## Settings and extras
- **Shuffle / Repeat / ReplayGain:** ReplayGain tags are read, but the gain is not applied yet.
- **Equalizer:** a parametric equalizer with presets; you can import AutoEQ-style text.
- **Cast to TV:** sends the current file, unchanged, to a Google Cast device on your network. The phone serves only
  that file, only to that TV, over unencrypted HTTP.
- **Theme:** Silver, Black, Slate, Paper, and four that move with the music: Pulse, Aurora, Grooves and Halftone
  (Android 13+; they stand still in power-saver mode or when system animations are off).
- **Click Sound, Haptics, Volume Keys Scroll, Library Folders, Rescan, About.**
- **Extras:** Clock, Sleep Timer (15 to 90 minutes, or end of track), and two games: **Rebound** (bricks) and **Helm**
  (sailing, with the wheel as the helm).

## Spotify
A separate menu that remote-controls the **official Spotify app**; no Spotify audio goes through this app, so the
FLAC features and Signal Path do not apply to it. It needs Spotify **Premium** and your own Spotify app credentials:
1. Go to the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and create an app.
2. Add the redirect URI `flacplayer-spotify://callback`.
3. In the player, open **Spotify → Enter Client ID** and type the app's Client ID.
4. Choose **Sign In** and approve in the browser.

Then browse Liked Songs, Playlists and Albums, search, and use **On Spotify Now**. Inside the Spotify menus the wheel's
⏯ ⏮ ⏭ control Spotify; everywhere else they control local playback. **Setup Steps** in the app repeats this list.

---

## Troubleshooting
| Problem | Try this |
|---|---|
| No music shows up | Allow audio access in Android's app settings, then **Settings → Rescan**. For custom folders use **Add Folder**. |
| The APK will not install over an old one | The old build used a different signing key: uninstall it first (this clears its data). |
| Album Drop does not list the phone | Same Wi-Fi? Is the phone on **Connect to PC**, with the screen on? Type the phone's address into **Or address**. On Windows allow the firewall prompt for local discovery; some routers block multicast. |
| "Cannot reach the phone" | Reopen **Connect to PC** on the phone (the code changes each time) and check the address. |
| Wrong code, then locked | 10 wrong codes lock the receiver. Leave **Connect to PC** and open it again to get a new code. |
| macOS says the app cannot be opened | Right-click the app, choose **Open**, then **Open**. |
| Windows SmartScreen warning | **More info → Run anyway**. The app is not code-signed. |
| Signal Path shows no Bluetooth codec | Needs Android 13+, **Nearby devices** permission and the one-time pairing. Some phones do not allow it. |
| Animated themes look still | Power-saver mode or system animations off, or Android older than 13. |
| Spotify will not sign in | Check the redirect URI is exactly `flacplayer-spotify://callback`, the Client ID is right and the account is Premium. |

---

## Build from source

### The Android app
Needs Android Studio (or JDK 17+) and the Android SDK with platform 37. Set `ANDROID_HOME`, or open the project
in Android Studio once so it writes `local.properties`.

```bash
./gradlew :app:assembleDebug
```

```bash
./gradlew testDebugUnitTest :core:signalpath:test
```

The APK is in `app/build/outputs/apk/debug/`. Runs on Android 10 (API 29) and later.

### Album Drop
| System | Needs | Build |
|---|---|---|
| macOS | Xcode command line tools | `mac/build.sh` (app appears in `mac/build/`) |
| Windows | .NET 8 SDK | `dotnet build windows/AlbumDrop.csproj -c Release` |
| Linux | .NET 8 SDK | `dotnet publish linux/AlbumDrop.Linux.csproj -c Release -r linux-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o linux/publish` |

More in [windows/README.md](windows/README.md) and [linux/README.md](linux/README.md).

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

## Layout
| Folder | Contents |
|---|---|
| `app` | Navigation and wiring |
| `ui/wheel`, `ui/screen` | The wheel, screens and themes |
| `core/*` | Library, playback, Signal Path, torrents, Spotify, desktop transfer |
| `mac`, `windows`, `linux`, `shared` | Album Drop for each system (`shared` holds the code Windows and Linux have in common) |
| `design` | Album Drop's icon and the script that draws it |
| `probe`, `milestone0` | Early Bluetooth feasibility test |

## Legal
Inspired by click-wheel players; not affiliated with or endorsed by Apple, Spotify or any other company.
Download only music you have the right to. Third-party components are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Licence
[Apache 2.0](LICENSE). Third-party components keep their own licences.
