# FLAC Player for Android 17 — click-wheel–style UI

Project plan and design decisions; this file is the source of truth for scope. What is built is tracked in
`progress.md`.

## Vision
A local FLAC player for people who own their music (MP3 is supported too, added 2026-12-19, and is shown
as lossy). The UI recreates the *feel* of 2000s click-wheel music players
(small "LCD" screen on top, circular touch wheel below, drill-down menus, tactile scrolling), while the audio engine
takes FLAC seriously: hi-res, gapless, ReplayGain, bit-perfect USB output, and full transparency about what actually
reaches the listener's ears (see "Signal Path").

## Legal / trade dress rules (must follow)
- Inspired-by only. Do NOT use the "iPod" name, Apple fonts (Chicago, Myriad), Apple icons, Apple's click sound,
  or the name "Cover Flow".
- All artwork, icons and sounds are original. Use open fonts (e.g. an open pixel font for menus, Inter for Now Playing).
- The app name is still to be decided (placeholder only).

## Tech stack
| Area | Choice |
|---|---|
| Language/UI | Kotlin + Jetpack Compose (custom drawing on `Canvas`) |
| SDK | `targetSdk`/`compileSdk` 37 (Android 17), `minSdk` 29 |
| Playback | Media3 ExoPlayer (built-in FLAC extractor; platform MediaCodec decode) |
| Background/remote | Media3 `MediaLibraryService` + `MediaSession` (notification, lock screen, BT buttons, Android Auto) |
| Library | MediaStore (`READ_MEDIA_AUDIO`) + optional user-picked folders (SAF tree), indexed into Room |
| Tags/art | Own FLAC metadata parser (STREAMINFO, VORBIS_COMMENT, PICTURE); fallback `folder.jpg`/`cover.jpg`; Coil for images |
| DI | Hilt (or manual wiring) |

## Android 17 (API 37) constraints to design for
These are from memory. Check them against the official API 37 behavior-changes page.
- **Large screens:** apps targeting API 37 cannot lock orientation or resizability on screens 600dp and wider. Build an
  adaptive layout from day one: screen above the wheel on phones; side by side in landscape, on tablets and on
  unfolded foldables.
- **Edge-to-edge is enforced:** handle window insets around the device frame.
- **Predictive back:** system back = MENU button, with a "slide back" animation between menu levels.
- **Foreground service:** declare `foregroundServiceType="mediaPlayback"` and handle audio focus correctly.
- **Bit-perfect USB:** `AudioManager.setPreferredMixerAttributes` with `MIXER_BEHAVIOR_BIT_PERFECT` (API 34+) for
  24/96 and 24/192 to USB DACs without resampling.

## Click wheel (core component, `:ui:wheel`)
- **Rotation:** take the touch angle with `atan2` relative to the wheel center and accumulate the delta. Every ~15° is
  one detent (one scroll step). Speed up on fast spins so long lists stay usable.
- **Zones:** center = Select; top = MENU; left = ⏮; right = ⏭; bottom = ⏯. A long press on ⏮/⏭ seeks. The center has
  a dead zone for rotation.
- **Feedback:** each detent fires a haptic tick (`VibrationEffect.Composition`, `PRIMITIVE_LOW_TICK`) and plays an
  original, optional click sound via `SoundPool`.
- **Other input:** D-pad, keyboard, volume rocker (optional, to scroll) and full TalkBack support. The wheel must expose
  normal list semantics, never an accessibility dead end. Build this in milestone 1, not later.
- **Gestures:** swiping on the screen itself also scrolls.

## Screen look
- The menu sits on a 4:3 "LCD" panel: a title bar with a play-state icon and a battery icon, rows highlighted with a
  blue gradient, `>` chevrons, and an optional split view with art on the right.
- Menu levels slide in horizontally.
- **Themes:**
  - *Silver:* silver face, white wheel.
  - *Black:* black face, black wheel.
  - *Slate:* slate-blue face, near-black wheel with thin outline glyphs and a grid icon for MENU; a dark, immersive
    screen where the artwork fades into the background.
  - *Paper:* white face, four separate buttons around the scroll ring, a monochrome grey-green screen with an
    inverted highlight, no art pane, pixel grid and vignette.
  - *Pulse:* sand under film grain on the face, shaped by the album cover's colour patches (drawn by an AGSL
    shader on its own surface, API 33+; a still colour below that). Bass spikes speed the ripples up, treble
    spikes slow them down. Animates only while the app is in front and music plays; still in power saver or with
    system animations off. CPU: 23% of one core while animating, accepted.
  - *Aurora* (curtains of light), *Grooves* (rippling record grooves around the wheel) and *Halftone* (a
    printed dot screen): more visualizers with Pulse's wheel, surface and rules. CPU on a phone not measured.
  - Themes may take their mood from classic and concept players, but the trade dress rules above still apply.

## Menu tree
- **Music:** Playlists · Artists · Albums · Songs · Genres · Composers · **Folders** · Album Wall (an original 3D
  album shelf)
- **Shuffle Songs**
- **Now Playing:** art, title/artist/album, progress bar, "3 of 12", and a format badge such as `FLAC 24/96 → LDAC 990`
  (pressing it opens Signal Path). Pressing the center button cycles: scrubbing → rating → shuffle.
- **Settings:** Shuffle/Repeat, ReplayGain (track/album/off), EQ, click sound, haptics, theme, library folders, rescan,
  output (bit-perfect USB), Signal Path setup (headphone pairing), About
- **Extras:** clock, sleep timer, **Rebound** (brick game) and **Helm** (sailing game; the wheel is the helm),
  both original (2026-12-21)
- **Get Music:** search, magnet link, torrent file, downloads (see "Downloads")
- **Connect to PC** (under Get Music): send albums from the desktop app (macOS, Windows, Linux) and manage the library from it (see "Desktop transfer")
- **Spotify:** remote control for the official Spotify app (see "Spotify")

## Downloads (added 2026-12-19)
- Search covers only music shared with permission: the Internet Archive's Live Music Archive (`etree`) and
  netlabels. Do not add piracy indexes.
- Search results download their FLAC files over HTTPS with checksum verification. Magnet links and `.torrent` files
  the user supplies go through libtorrent4j. The Archive's own torrents are not used: their servers require HTTPS,
  and libtorrent cannot make TLS web-seed connections on Android.
- Only FLAC files are kept, saved to `Music/FLAC Player/`. Wi-Fi only by default; no seeding after completion.

## Spotify (added 2026-12-19)
- A separate menu; the local library is unchanged. It browses Liked Songs, playlists, albums and search through the
  Spotify Web API and starts playback in the official Spotify app (Spotify Connect). No Spotify audio passes through
  this app, so FLAC features and Signal Path do not apply to it.
- Sign-in is authorization code with PKCE, redirect `flacplayer-spotify://callback`. No client secret. Each user
  creates their own app in Spotify's dashboard and enters its Client ID. Premium is required.
- No added libraries (`HttpURLConnection`, `org.json`). Tokens are kept in the no-backup folder.
- Inside the Spotify menus the wheel's ⏯ ⏮ ⏭ control Spotify; elsewhere they control local playback.
- Check Spotify's developer terms before publishing the app.

## Desktop transfer (added 2026-12-19; Windows and Linux 2026-12-21)
- *Album Drop* is the desktop app: `mac/` (SwiftUI, built with `mac/build.sh`), `windows/` (WPF, .NET 8) and `linux/` (Avalonia,
  .NET 8), the last two sharing the code in `shared/`. `:core:transfer` is the receiver in the app.
- The desktop app also lists the phone's music as albums and songs with their sizes, and deletes songs. Android's own
  confirmation appears on the phone first. Songs in hand-added (read-only) folders cannot be deleted.
- The phone listens only while the Connect screen is in front, advertises `_flacdrop._tcp`, and shows a new 6-digit
  code each time (10 wrong codes lock it). Local IPv4 connections only. **The connection is not encrypted.**
- Imported albums always go to the phone's `Music/` folder, in a folder named as on the computer. FLAC and MP3.
- Android does not allow loose images in `Music/`, so the desktop app puts `cover.jpg`/`folder.jpg` into the sent copy
  of tracks that have no picture. Audio data and the computer's files are unchanged.
- Android 17 needs the `ACCESS_LOCAL_NETWORK` permission.

## Casting (added 2026-12-20)
- Settings → Cast to TV sends the current file unchanged to a Google Cast device on the same network. No Google SDK.
- The phone serves only the offered file, only to that TV, over unencrypted HTTP.

## Choosing covers (added 2026-12-19)
- Music → Missing Covers lists albums with no picture; an album's page ends with *Choose Cover* (or *Change Cover*).
- Up to five options from MusicBrainz + Cover Art Archive and Deezer (no accounts). Only the album and artist names
  are sent, and only when the picker is opened. The user always picks; nothing is applied automatically.
- The chosen picture is kept in the app's own storage, keyed by album and album artist. The music files are unchanged.
- Check both services' terms (artwork rights included) before publishing the app.

## Signal Path: knowing exactly what reaches the ears
Requirement: when a Bluetooth device is connected, the user must see exactly which codec, sample rate, bit depth and
bitrate the system is sending to the headphones.

### Platform findings (milestone 0, Pixel 9 Pro XL, Android 17)
Details and samples are in `milestone0/`.
- A normal app **can** read the codec, sample rate, bit depth and channel mode: `BluetoothA2dp.getCodecStatus`
  (called by reflection) works once the user has confirmed a **companion device association** (CDM) with the
  headphones. Without it the call throws `SecurityException`. No Shizuku is needed.
- The `CODEC_CONFIG_CHANGED` broadcast delivers the same status when headphones connect, so no polling is needed.
  Do not assume it arrives after the matching `AudioDeviceCallback`.
- Neither the method nor the broadcast action is in the public SDK. A later release could close them, so always
  degrade to the Basic level.
- A2DP offload is on, so the encoder byte counters stay at zero: there is **no live bitrate** on this phone.
- Seen: 96 kHz source → 48 kHz mixer → Bluetooth AAC at 44.1 kHz. Show every resampling step.
- Tested with one AAC headset only. LDAC, aptX, LE Audio, other manufacturers and USB DACs are untested.

### Levels of detail
| Level | How | Shows |
|---|---|---|
| Basic (always on) | `AudioDeviceCallback` + the player's routed device | Headphone name, connection type (classic A2DP / LE Audio / SCO), source format |
| Precise (opt-in, one-time pairing) | CDM association, then `getCodecStatus` and the codec broadcast | Codec (SBC/AAC/aptX/aptX HD/aptX Adaptive/LDAC/LC3), sample rate, bit depth, channel mode, LDAC quality (from `codecSpecific1`, untested) |
| Fallback | Deep link to Developer options | The same codec info in Android's own UI |

Shizuku and a `dumpsys` parser are **not planned**. Reconsider only if a phone or codec needs something the codec
status does not carry.

### Signal Path screen
Follow each step of the audio chain and mark it **lossless ✓** or **lossy/resampled ⚠**:
```
Source     FLAC 24-bit / 96 kHz        ≈ 2,800 kbps (lossless)
Decoder    PCM 24/96                   ✓ lossless
Mixer      resampled → 48 kHz          ⚠ resampled
Bluetooth  LDAC 990 kbps · 24/48       ⚠ lossy
Device     <headphone name>
```
- Explain the limits when useful (e.g. "your headphones negotiated SBC; enable LDAC in Developer options"). The app
  does not switch codecs.
- Be honest: Bluetooth is lossy except aptX Lossless, on the few devices that support it. Rough ceilings: SBC ≈ 328,
  AAC ≈ 256–320, aptX 352/384, aptX HD 529/576, LDAC 330/660/990, aptX Adaptive ≈ 279–420 kbps;
  LE Audio LC3 is variable.
- Above 48 kHz the Android mixer resamples unless bit-perfect output is active. Always show the real output rate.
- A USB DAC in bit-perfect mode should show a fully green path.
- Keep sample codec statuses from real devices as test data, and degrade gracefully to the Basic level.

## Architecture
```
:app                 – navigation, DI, adaptive scaffold (screen + wheel)
:ui:wheel            – ClickWheel composable, input math, haptics
:ui:screen           – LCD menu list, Now Playing, Album Wall, Signal Path, themes
:core:library        – MediaStore/SAF scanner, FLAC tag parser, Room DB
:core:playback       – MediaLibraryService, queue, ReplayGain AudioProcessor, USB bit-perfect output
:core:signalpath     – combines source format + player output format + routed device + BT codec status
                       (companion pairing) into one live StateFlow
```
`:core:spotify` holds the Spotify sign-in and Web API client.
`:core:transfer` receives albums from the desktop app (`mac/`, `windows/`, `linux/`).
`:core:torrent` holds the Internet Archive search and downloads, the torrent session and the download service.

MVVM: screens collect `StateFlow`s and wheel events become navigation and list-position actions. A shared Media3
`MediaController` keeps the UI and the notification in sync.

## Milestones
0. **Feasibility test (done 2026-12-19, one phone and headset):** a throwaway app (`probe/`) checked the codec
   API and the routing APIs with real headphones.
1. **Skeleton:** project setup, themes, the wheel component, and menu navigation on fake data, with accessibility
   included. Checkpoint: "does it feel right".
2. **Library:** scanning, FLAC tag parsing, Room index, artwork, and incremental rescans using MediaStore generation
   numbers.
3. **Playback:** service, queue, Now Playing, notification/lock screen, Bluetooth controls.
4. **Hi-fi:** gapless playback, ReplayGain, bit-perfect USB output, format badge, `.m3u` playlists, **Signal Path screen
   + companion pairing for codec status**.
5. **Polish:** Album Wall, adaptive layouts for tablets and foldables, TalkBack pass, sleep timer.
6. **Release:** test on a 10k+ track library, a USB DAC, a foldable and several BT codecs; publish on Play Store.

## Main risks
- Accessibility of the custom wheel input: handled in milestone 1.
- Scan speed on large libraries: incremental indexing, lazy tag parsing.
- Mixer resampling above 48 kHz; report it honestly.
- Bluetooth codec info is not public API; it may differ across OEMs or be closed in a later release.
- Trade dress: keep every visual original.
