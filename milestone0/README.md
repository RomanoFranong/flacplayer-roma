# Milestone 0: feasibility test

The throwaway app is in `probe/` ("Audio Probe" on the phone). Delete it and its line in
`settings.gradle.kts` once this milestone is closed. It logs to logcat tag `PROBE` and to
`/sdcard/Android/data/dev.flacplayer.probe/files/probe.txt`.

## Test steps (phone unlocked, headphones connected)
1. Open Audio Probe and allow "Nearby devices".
2. Reconnect the headphones while it is open (tests the codec-change broadcast).
3. Press 1 (probe), then 2 (test tone). The tone is quiet; lower the volume first anyway.
4. Press 3 and pick the headphones (tests whether a companion association unlocks the codec getter).
5. Optional: install Shizuku, start it, press 4.

`adb shell dumpsys bluetooth_manager` runs as the same shell user as Shizuku, so samples for the
parser can be collected over adb. Remove device names and addresses before saving any here.

## Results (2026-12-19)
Pixel 9 Pro XL, Android 17 (API 37), one classic A2DP headset that supports AAC and SBC.

| What | Normal app | Notes |
|---|---|---|
| Output device type, routed device | Yes | `AudioTrack.routedDevice` reported `bt_a2dp` |
| Codec from `AudioDeviceInfo` | No | Only says 48000 Hz; not the Bluetooth codec or rate |
| `getSupportedCodecTypes()` | No | Needs `BLUETOOTH_PRIVILEGED` |
| `getCodecStatus` by reflection | No | `SecurityException`: no companion (CDM) association |
| **`getCodecStatus` after a CDM association** | **Yes** | AAC, 44.1 kHz, 16-bit, stereo, specific1=133. One user confirmation, no Shizuku |
| `dumpsys bluetooth_manager` | No | Needs `android.permission.DUMP` |
| **Codec-change broadcast** | **Yes** | `CODEC_CONFIG_CHANGED` with the full codec status, on reconnect. Received with `BLUETOOTH_CONNECT` and a CDM association; not tried without the association |
| `dumpsys` through Shizuku | Not tested | Shizuku not installed; the adb shell sees what Shizuku would |

- Android logged no hidden-API warning for `getCodecStatus`. It is still not in the public SDK,
  so a future release could close it.
- **No live bitrate on this phone:** A2DP offload is on, so every encoder byte counter in `dumpsys`
  stays at 0. `dumpsys` shows only "AAC bitrate mode: Variable".
- **Resampling:** the 96 kHz test tone went into a mixer output running at 48 kHz (from
  `dumpsys media.audio_flinger`), while the codec was at 44.1 kHz. It appears to be resampled twice.
- `getSupportedMixerAttributes` was empty for every built-in and Bluetooth device. No USB DAC tested.

The broadcast arrived just before the A2DP device appeared in `AudioDeviceCallback`, so Signal Path
must keep the latest status and not assume an order. The action name is not in the public SDK.

### What this changes in CLAUDE.md (not edited yet)
The "Precise" Signal Path level can use a companion association instead of Shizuku. Shizuku would
only add what `dumpsys` has beyond the codec status, which on this phone is very little.

### Not covered
LDAC, aptX and LE Audio headphones, other manufacturers, USB DAC.

### Sample
`samples/pixel9proxl_api37_aac_offload_bluetooth_manager.txt` keeps only the A2DP service and codec
state sections, with names and addresses removed.
