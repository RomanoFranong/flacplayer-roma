# Progress

Scope and design decisions live in [CLAUDE.md](CLAUDE.md). This file tracks what is actually built.
Last updated: 2026-12-19.

## Status by milestone
| # | Milestone | State |
|---|---|---|
| 0 | Feasibility test (codec API, `dumpsys` via Shizuku, routing) | **Done** on one phone and one AAC headset: codec status and change broadcast work without Shizuku after a companion pairing. See [milestone0/README.md](milestone0/README.md) |
| 1 | Skeleton: themes, wheel, menus on fake data, accessibility | **Built, waiting for the "does it feel right" check** on a real phone |
| 2 | Library: scanning, FLAC tags, Room, artwork | **Built**, checked on the emulator; not yet with a real collection |
| 3 | Playback: service, queue, notification, Bluetooth | **Built**, checked on the emulator; Bluetooth buttons not yet |
| 4 | Hi-fi: gapless, ReplayGain, bit-perfect USB, Signal Path | **Parked as good enough**: Signal Path and 24-bit output done, the rest not started |
| 5 | Polish | **Built** (0.4.0): Album Wall, fold-aware layouts, screen-reader pass, sleep timer. TalkBack and a real foldable not yet tried |
| 6 | Release | Not started |

## What works
- **Modules:** `:app`, `:ui:wheel`, `:ui:screen`, `:core:library`, `:core:playback`, `:core:signalpath`.
- **Wheel and menus:** 15° detents with fast-spin acceleration, five zones, hold ⏮/⏭ to seek, haptics, click sound,
  predictive back.
- **Themes:** Silver, Black, Slate, Paper (Paper's title bar and menus use Pixelify Sans, OFL).
- **Library:** FLAC files from MediaStore plus folders picked in the system picker; own tag parser; Room index;
  incremental rescan on every app start (generation numbers); duplicates between the two sources are merged.
  Albums are grouped by name and album artist.
- **Artwork:** embedded picture, `cover.jpg`/`folder.jpg`, then the system thumbnail (Coil).
- **Playback:** Media3 library service, notification and lock screen controls, media buttons, audio focus, pause on
  unplug, shuffle (starting from the chosen song), repeat, seek, sleep timer in the service.
- **Signal Path:** source → app output → Android mixer → Bluetooth codec → device, each step marked. The codec needs
  Android 13+, "Nearby devices" and a one-time pairing from that screen.
  Confirmed on the Pixel 9 Pro XL with BT20 Pro headphones (0.3.1): AAC 44.1 kHz, mixer at 48 kHz. The Now Playing badge adds the codec.
- **24-bit output:** the player hands Android 32-bit float, so 24-bit files are not cut to 16 bits.
- **Ratings** are saved. **Playlists** are two automatic lists: Favourites (4 stars or more) and Hi-res.
- **Layout:** stacked in portrait; side by side in landscape or at 600dp and wider.

## Downloads (0.5.0, outside the milestones)
- **Get Music:** Internet Archive search (live concerts and netlabels, FLAC only), magnet links, `.torrent` files.
- Checked on the emulator: a search result and a test torrent (web seed on the local network) both downloaded and
  appeared in Songs; the torrent's non-FLAC file was skipped.
- Not checked: a magnet link, peer-to-peer transfer from real peers, pause/resume/cancel, Wi-Fi only on a metered
  network, long downloads in the background, anything on the phone.
- Limits: HTTPS web seeds do not work (libtorrent TLS on Android), so torrents that rely only on them never start.
  Android caps this kind of background service at about 6 hours a day. Cover images are not saved.
- libtorrent4j (MIT) and libtorrent (BSD) need licence notices before release.

## Equalizer and casting (0.16.0)
- Settings → Equalizer: parametric EQ on the LCD (0.17.0: graph above rows; Select picks a value, the wheel
  turns it, MENU lets go; band points drag) (up to 12 bands; peak, shelves, passes; preamp; built-in and saved
  presets; paste/copy in the common "Filter 1: ON PK Fc …" text form). Model in `core/signalpath/Equalizer.kt`,
  audio stage `EqualizerSink` (works with float output). Signal Path shows it as a change. Not yet judged by ear.
- Settings → Cast to TV: own Cast protocol client (`core/playback/cast/`, no Google SDK). The phone serves the
  current file over plain HTTP to the TV only; the local player keeps the queue, silent, and follows the TV's
  position. EQ and gapless do not apply on the TV; volume keys reach the TV only while the app is in front.
- Checked against a stand-in TV on the emulator (launch, load, fetch, pause, skip, volume, stop). Not yet on a real TV.

## Power (0.17.0)
- The 250 ms progress/output loop now runs only while the app is in front.
- Release builds are shrunk and optimised (R8; APK 59 MB → 35 MB). libtorrent4j is kept by name.
- Visualizers draw at half rate through quiet passages; cast heartbeat every 5 s instead of 2.
- CPU on the emulator, % of one core, before → after: Now Playing 4.3 → 3.1, background 1.6 → 1.3,
  Pulse 9.3 → 6.8. Not measured on a phone; battery drain not measured.

## Polish (2026-12-21)
- Now Playing: the control strip under the cover has a fixed height, so the cover keeps its size in every mode.
- Aurora: drifts at its own constant pace; brightness follows the kick (bass spikes).
- Home: the art pane is a mosaic of real covers, four rows edge to edge, random order, drifting left to right
  (whole-pixel tiles, one layer move per row). No Unknown Album; falls back to the old sleeve without covers.
- Settings → About: a spinning compact disc in big pixels (theme colours; Paper palette on Paper), 11 steps a second.
- Album Wall no longer lists Unknown Album.

## Games (Extras)
- Extras → Rebound: a brick game (original name and look). Wheel slides the paddle, centre launches/pauses, a drag
  also moves it. Three lives, levels with new brick layouts, tougher rows later.
- Extras → Helm: sail a ship on a sea that wraps round; the wheel is the helm (sets the rudder, which eases back),
  centre casts off then changes the sail (slow/half/full). Gather the buoys, keep off the rocks; three hulls.
- Input reaches a game as running totals in `AppState.game`; the games are plain Kotlin classes with tests
  (`GamesTest`) and only ask for frames while in play and in front. Each game keeps its best five scores (`HighScores`, own preferences file); "Best" shows on the start overlay and the
  top five on game over.

## Trailer
- `trailer/FLACPlayer-trailer.mp4` (60 s, 1080p60). Sources in `trailer/src/`: demo albums (`covers.swift`,
  `library.py`), original music (`music.py`), emulator recordings (`record.sh`), assembly (`build.sh`,
  `compose.swift`). `compose.swift` is timed to one set of recordings; check the clip offsets after re-recording.

## Theme menu (0.15.0)
- Settings → Theme is a list with a still miniature of the highlighted theme beside it; select applies it.

## Output device on Now Playing (0.14.0)
- Top right of Now Playing: an icon and the device (phone speaker, wired, USB or Bluetooth by name). Opens Signal
  Path. Updates when devices connect, and every few seconds for a change made in Android's output switcher.
- Seen on the emulator with the phone speaker only; headphones and USB not checked.

## Album Wall (0.13.0)
- Shuffled each time it is opened from the menu; the order stays while you go into an album and back.
- Behind the sleeves: the front cover blurred, with the edges lightened; the title sits on a plate of the screen colour.

## More visualizer themes (0.12.0)
- Aurora, Grooves, Halftone in `Visualizers.kt`; same inputs and drawing surface as Pulse.
- Checked on the emulator while playing: all three draw with no shader errors. CPU not measured on the phone.

## Choosing covers (0.11.0)
- `CoverSearch` and `CoverStore` in `:core:library`, `CoverPickerScreen` in `:ui:screen`.
- Checked on the emulator against the real services: missing album found, five options, picked a Deezer one, shown in
  Now Playing and kept after a restart.
- Removing the app removes the chosen covers. Albums named "Unknown Album" cannot be searched.

## Library management from the Mac (0.10.0, Album Drop 1.1)
- Phone: Get Music → Connect to Mac. Mac: Library tab (free space, albums and songs with sizes, sort by size or
  name, select, delete).
- Checked on the emulator with the Mac app's `--list` and `--delete`: declining on the phone deletes nothing,
  accepting deletes, hand-added folder songs are refused. Library tab layout rendered with sample data.
- Not checked: clicking through the Mac window against a real phone.

## MP3 support (0.9.0)
- Library, playback, artwork, Signal Path ("MP3", lossy) and Mac transfer. `bits == 0` marks MP3 in the index.
- Tags come from Android's `MediaMetadataRetriever`; no ReplayGain tags for MP3. Downloads stay FLAC only.
- MP3s already on the phone appear if Android marks them as music.

## Mac transfer (0.8.0)
- Get Music → Receive from Mac, plus *Album Drop* (`mac/build.sh` → `mac/build/Album Drop.app`; also
  `--send host[:port] code folder…` from a terminal).
- Checked, emulator through adb port forwarding: wrong code refused, files saved to `Music/<album>/CD2/…`, resend
  skipped, cover embedded with identical decoded audio, listening stops on leaving the screen or the app.
- Not checked: discovery by name and the Mac window itself against a real phone over Wi-Fi.

## Spotify menu (0.7.0)
- Main menu → Spotify: Setup Steps, Enter Client ID, Sign In; then On Spotify Now, Liked Songs, Playlists, Albums,
  Search, Open Spotify App, Sign Out. Lists stop at 200 entries; search returns ten songs and ten albums.
- **Needs the user:** Spotify Premium, the Spotify app, and a Client ID from developer.spotify.com/dashboard with the
  redirect URI `flacplayer-spotify://callback`.
- Checked on the emulator against a fake local server (a temporary build, not kept): sign-in and token exchange,
  playlist → play a song with its playlist as context, waking an idle device, pause, search, error messages.
- **Not checked against the real Spotify**: no account or Client ID was available.

## Pulse theme (0.6.3)
- Sand and film grain, shaped by the cover (96×96 px soft masks), 24 fps on a half-size surface with its own thread.
  Audio is only read on its way to the output; no sample changes and no microphone permission.
- Release build (`./gradlew :app:assembleRelease`, signed with the debug key for now) is much lighter than debug.
- Measured on the Pixel 9 Pro XL with 0.6.2, playing, Now Playing on screen, from `/proc` over 30 s: **23% of one
  core** (main thread 7.6, RenderThread 5.4, audio 2.7, JIT 1.4 just after install, sand thread 1.2 + driver 0.9).
  The target was 10%; on 2026-12-19 the user accepted 23%. `top -n 1` gave wildly wrong totals on the phone; use `/proc/<pid>/stat`.
- 0.6.3 updates the track time once a second instead of twice. Built, not installed or measured.

## Milestone 5
- **Album Wall:** a record crate; turn the wheel or drag to flip, Select opens the album.
- **Layouts:** side by side on wide windows, split at a half-opened fold; the LCD's contents scale with its size.
  On an upright tablet side by side leaves much of the face empty.
- **Screen readers:** the highlighted row, album and Now Playing mode are announced; title is a heading.
- **Sleep timer:** adds "End of Track", fades over the last 30 s, and shows a moon with minutes left.

## Not done yet
- Gapless has not been verified; ReplayGain (tags are stored, not applied), bit-perfect USB and `.m3u` playlists.
  ReplayGain will need handling for float output, which bypasses Media3's audio processors.
- Signal Path has no codec for LE Audio; LDAC is untested.
- Playback is not resumed after Android ends the app's process.
- Android Auto: only a minimal "All songs" list; not tested in a car or the Auto simulator.
- A `folder.jpg` for a file found through MediaStore shows in the app but not in the notification.
- Folder changes while the app is open appear after the next app start or Settings → Rescan.
- EQ and output settings are not there. No mini-game in Extras.
- App name "FLAC Player" and id `dev.flacplayer.app` are placeholders. Inter is not added.

## Verification
- 43 unit tests (tag parser, signal path, wheel math, navigation, layout, download paths, beat detection, cover shapes).
- Milestone 5 on the emulator: Album Wall, sleep "End of Track" and the 30 s fade (with a shortened timer), tablet
  landscape and portrait. Fold postures are only unit tested.
- Emulator (API 37) with generated FLAC files: permission prompt, scan, 16/44.1 and 24/96 playback, embedded and
  folder art, picked folder with `.nomedia`, deleted file removed, notification, media keys in the background, end of
  queue, shuffle, rating kept after restart.
- **Not checked:** real collection and large-library speed, Bluetooth headset buttons, audio focus with a call,
  haptics and click sound, TalkBack in use, tablet/foldable.

## To judge on a real phone
Installed on a Pixel 9 Pro XL (API 37) on 2026-12-19; feedback pending.

- Detent size and acceleration thresholds (`WheelMath.kt`).
- Resting a finger on ⏮/⏭ for 450 ms before rotating seeks instead of scrolling.
- With a keyboard, Enter activates the highlighted row, not the Tab-focused one.

## Build
Needs a JDK (Android Studio's works) and the Android SDK with platform 37.1.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleDebug testDebugUnitTest
```
APK: `app/build/outputs/apk/debug/app-debug.apk`

## Notes
- Versions: AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, Gradle 9.9.4.
- `compileSdk` is 37.1 (required by this Compose version); `targetSdk` 37, `minSdk` 29.
- No Hilt: wiring is manual (`LibraryRepository.get`).
- Lint the app's modules, not `:probe`, which has known errors.
- The folder is not a git repository yet.
