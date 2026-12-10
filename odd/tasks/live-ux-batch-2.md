# Live UX batch 2: alternative sources, memory budget, LAN channel editor

Branch: main · Runner: `./gradlew :core:testDebugUnitTest :app:testDebugUnitTest`
Requested with the deep-optimize pass: correctness first, every rule pinned by a test, no behavior lost.

## Specs

- **S1 Alternative sources per channel.** A channel can carry extra URLs beyond its playlist one. Playback walks the primary URL's format ladder first, then each alternative in order. When the network retries of one URL are exhausted, or the error is not retriable, the player advances to the next source by itself; the error only appears when the whole ladder is exhausted. The phone editor can add and delete them, because typing a URL with a TV remote is punishment.
- **S2 Memory budget for multiview.** Simultaneous panes are capped from the Java heap: low-RAM or ≤128 MB allows 4, ≤256 MB allows 6, more allows all 12. Picking a larger layout lands on the largest allowed one and the screen says why. A saved mosaic from a bigger box is trimmed on restore.
- **S3 LAN channel editor.** Settings → Channels → "Edit channels from your phone" serves a page on the LAN with an unguessable token: hide, rename, manual number, favourite, and the channel's alternative sources. Changes apply immediately. The server stops when the dialog goes away or after ten idle minutes.

## Tasks

| ID | Spec | Route | Status | Evidence |
|----|------|-------|--------|----------|
| T4 | S1 | inline | done | `PlaybackLadder` + 4 tests; `IptvPlayer` walks sources after hints; on device: source added/deleted through the API and persisted (`stream_sources` row), channel still plays HEVC with a source present |
| T5 | S2 | inline | done | `DeviceMemoryBudget` + 5 tests; clamp in `MultiviewViewModel.setLayout` and `restore`; not triggered on the Shield (heap above the cap) |
| T6 | S3 | inline | done | server + page; on device: 15,296 channels, search page 703 B vs 2.1 MB full list, favourite toggle written to the DB, stop on close and on leaving the screen |

## Log

L2 (user): "Haz 5 6 y 7 con el deep optimize"

## Discoveries

- `PlaybackService` already starts while the app is in the foreground and uses the mediaPlayback type, so the Android 17 background-audio hardening is a verification item, not a rewrite.
- Favourites have no user order in this app: they are a filter over the playlist order. The editor therefore edits hidden, name, number, favourite and sources, not a favourite ordering that does not exist.
- The editor first shipped as one 2.1 MB JSON with 15k rows. Server-side search plus 200-row pages cut a search to 703 bytes; a phone can render that.
- Leaving the settings screen left the server listening. The dialog now stops it on disposal (`DisposableEffect`), verified with curl: 200 while open, connection refused after leaving.

## Not verified

- The long-press menu on device: `adb input keyevent --longpress` sends no key repeat and no long-press flag, so the row handler cannot be exercised from the host. The FLAG_LONG_PRESS branch was added for remotes that report it that way; real remote presses repeat.
- The multiview clamp on device: the Shield's heap is above the 256 MB threshold, so no layout is reduced there. Covered by unit tests.

## T7 — quality badges (user idea)

L3 (user): "Y si a medida que vemos canales vamos guardando la info de su bitrate y resolución? Podria ser interesante para saber desde el menu cual se ve mejor"

- `StreamStats` (v23) stores the **best** picture seen per channel; only improvements overwrite, so one bad night does not downgrade a channel.
- Sample taken 20 s after a live channel starts (the bitrate estimate has settled; a zap-through records nothing). Declared `videoBitrate` wins; the measured throughput is the fallback.
- Badge in the channel row: `1080p · 4.3 Mbps`. `ChannelQuality` (resolution first, then bits) has 4 tests.
- Verified on the Shield: channel 1 recorded `1920×1080 / 4.3 Mbps` and the badge shows `1080p · 4.3 Mbps` in the list.
- Not done: sorting or filtering the list by quality; it is the natural next step.

## T8 — coverage for channels never watched

L4 (user): "Eso estaría bien pero si no hemos revisado todos..."

- `ChannelQuality.estimate(name)` reads the provider's own tag (4K/UHD, FHD/1080, HD/720, SD) token by token, so "HDR" and "FHD" are not mistaken for "HD". Three tests.
- The row shows the measured badge when it exists, otherwise `≈ 1080p` from the name; channels with neither show nothing.
- "Best picture" chip sorts: measured first (resolution, then bitrate), then estimated by the name's tag, then the rest, keeping the normal order inside each group.
- SQL: both paging queries join `stream_stats` and normalise the name (|, -, ., / and brackets to spaces) before the LIKE checks, so the SQL order matches the Kotlin estimate.
- Verified on the Shield: with the chip on, the measured 1080p channel came first, then `≈ 4K` channels, then the rest; chip off restores the normal order.
- Rejected: probing channels in the background. Opening N streams to measure them consumes the provider's concurrent connections (often 1–2), bandwidth and can trip anti-abuse; the honest coverage is the name tag plus what you actually watch.
