# Live UX batch: reminder auto-switch, frozen-picture recovery, guide text scale

Branch: main · Delivery: local commits (not made: the tree has every change since v0.4.8 uncommitted) · Runner: `./gradlew :core:testDebugUnitTest :app:testDebugUnitTest`
Decisions on the discovery open questions were delegated by the user: "Aplica con tu criterio".

## Specs

- **S1 Reminder auto-switch (opt-in per reminder).** Creating a reminder offers two actions: notify only, or notify and switch. A switch reminder fires `REMINDER_LEAD_MS` (5 min) before `startUtc`. If the player is alive in the foreground, it switches to that channel automatically. Otherwise the notification carries a "Watch" action that opens the channel through `iptvplayer://play/<streamId>`. A reminder saved before the channel column existed never switches.
- **S2 Frozen-picture recovery.** When the player reports playing, is not buffering, has a video track, the position advances, and no frame has been rendered for 6 s, the player re-prepares the same source once (the same in-place recovery as `retry()`). A second recovery cannot happen within 30 s. Audio-only streams, pause and buffering never trigger it.
- **S3 Guide text scale.** A setting offers 1.0x, 1.25x and 1.5x. The scale multiplies the guide's channel name, programme title and time axis, and the row height grows with it so no text clips. The default stays 1.0x so nothing changes for existing users.

## Tasks

| ID | Spec | Route | Status | Evidence |
|----|------|-------|--------|----------|
| T1 | S2 | inline | done | `StallDetector` + 7 tests; `IptvPlayer` watchdog; 30 s live playback on the Shield with 0 false triggers |
| T2 | S3 | inline | done | `guideTextScale` setting; on-device: Appearance shows Guide text size, Large persisted 1.25, guide rows grew 128→160 px, restored to Normal |
| T3 | S1 | inline | done | `Reminder.autoSwitch/streamId`, migration 20→21, worker, `ReminderSwitcher`; on-device: "Remind and switch" created a row with `streamId=1, autoSwitch=1`; deep link `iptvplayer://play/1` opened the channel and played |

## Log

L1 (user): "De las preguntas abiertas no me interesa mucho de momento / Aplica con tu criterio"

Discovery candidates dropped after reading the code: the browsable channel overlay already exists (`ChannelOverlay`, `PlayerScreen.kt:1902`, focuses and scrolls to the current channel), timeshift already seeks the back buffer, programme search and reminders already exist, and the stream info panel already shows bitrate and dropped frames.

### Incidental fix found by on-device verification

`AdaptiveLoadControl` used `LoadControl by delegate`. Media3 1.11 turned every `LoadControl` member into a default that throws "not implemented", and Kotlin delegation does not forward default methods, so **every playback crashed** in the debug build (`getBackBufferDurationUs not implemented`, then `onStopped not implemented`). The wrapper now forwards every member explicitly. Verified: live HEVC channel decodes and plays on the Shield, no FATAL in logcat.

### Not observed end to end

The switch itself: the reminder fires from a 15-minute periodic worker and the test programme had already started, so only the deep-link fallback was exercised on device. The in-app path is covered by `ReminderSwitchTest` plus the same `switchTo` the zap uses.
