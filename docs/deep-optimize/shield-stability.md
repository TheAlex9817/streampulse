# Playback stability and Shield validation

Five reproduced playback and navigation defects, one additional crash found by the stress test
and one verification-fixture bug were fixed and validated. The complete 3-hour Shield
run passed without stalls or dropped frames. These results use a synthetic local
H.264 video stream, not live providers, Cast or audio playback.

## Verified results

| Check | Result |
|---|---|
| JVM test suite after final changes | 588 tests green |
| Android debug APK | Builds and installs alongside the existing 0.8.2 release |
| First video frame, local fixture | 66, 80 and 120 ms (render callback, not readiness) |
| Controlled failure and recovery | Local 503 → Failed → retry → first frame in 124 ms |
| Navigation | Back stops playback, shell reachable, Settings reached |
| 1000 channel changes | 1000/1000 targets published; 1000 transitions; 107 first frames rendered; final target frame 92 ms; no errors |
| Continuous playback | 10,800,000 ms (3 h), 180 checks, Playing at end |
| Video frame liveness | 107901 frames rendered, droppedFrames 0 |
| Process memory | 258726 KB → 273384 KB final, 302352 KB peak; growth 43626 KB vs 128000 KB limit |

The 1000-zap result counts both control-path publications and actual rendered
first frames. Fast channel changes complete before every intermediate channel
renders a first frame; only the final target frame latency is asserted.

The first 3-hour attempt failed at 120 s because the local test server replayed
an 8-second clip without advancing timestamps and faster than realtime. The
fixture was corrected to rewrite PTS/DTS/PCR and continuity counters and pace at
realtime. The production fix was unchanged by that test-harness correction.

## Changes

- `3c02555`: a consumed TV deep link no longer reopens the player when the
  activity is recreated; fresh intents still open the requested channel.
- `7be800e`: invalidates the playback channel cache on catalog changes, lets a
  numeric jump outside the selected category keep next/previous working, treats
  live and catch-up sources as distinct targets, and stops ineligible background
  audio when switching from radio to video.
- `ac347b9`: isolates `IOException` in each timeshift request thread so a player
  disconnecting mid-segment no longer kills the process.
- `3e8f676`, `ff1c38b`: opt-in `ShieldStabilityDeviceTest` and a valid continuous
  local TS fixture. Expensive tests require `-e shieldStability true`; the
  normal suite is unaffected. The fixture cleanup deletes only seeded playlists.

## Reproduce

```sh
./gradlew testDebugUnitTest --offline --rerun-tasks
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --offline
ANDROID_SERIAL=192.168.68.87:5555 adb -s "$ANDROID_SERIAL" install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s "$ANDROID_SERIAL" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$ANDROID_SERIAL" shell am instrument -w -e shieldStability true \
  -e class com.iptvplayer.ShieldStabilityDeviceTest#continuousPlaybackRunsPeriodicMemoryAndStallChecks \
  com.iptvplayer.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Optional arguments: `-e shieldStabilityHours 3`, `-e shieldStabilityCheckSeconds 60`,
`-e shieldStabilityZaps 1000`. Existing playlists and preferences are left intact.

## Review and follow-ups

Native review was approved and acknowledged for the playback session changes and
for the timeshift test/disconnect range. Non-blocking follow-ups: test recreation
of an unconsumed deep link, test adoption while backgrounded, make the adopted
player test await the coroutine rather than sleep, add failure isolation around
the catalog collector, and consider surfacing unexpected per-client timeshift
failures. No changes were made to stored formats or public APIs. Shipped in
StreamPulse 0.9.1 through the tagged release workflow.
