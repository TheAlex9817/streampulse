# IPTV Player

An IPTV player for Android phones and Android TV, built with Jetpack Compose and Media3.
The goal is a player that goes past TiViMate and IPTV Smarters: fast zapping on a
20k-channel list, a usable EPG grid, and playlists that refresh themselves.

This README describes **slice 1**, which is implemented and verified on a device:
playlist management, live TV, XMLTV EPG and background sync.

## Quick path

```bash
# Requirements: JDK 21 and Android SDK 35 (compileSdk). Everything else is in the wrapper.
export JAVA_HOME=/path/to/jdk-21

./gradlew :app:installDebug          # build and install on the connected device
./gradlew :app:testDebugUnitTest     # 23 unit tests, no device needed

adb shell am start -n com.iptvplayer.debug/com.iptvplayer.MainActivity
```

First run: **Playlists → Add playlist**, paste the link your provider gave you, and
the app decides whether it is an M3U file or an Xtream Codes portal. The XMLTV
guide is picked up from the playlist itself (`url-tvg`) or from the optional
XMLTV address field.

## What works today

| Area | Behaviour |
|------|-----------|
| Playlists | M3U link and Xtream Codes, auto-detected from the URL. Enable/disable, refresh, delete, per-playlist EPG URL and User-Agent. |
| Live TV | Paged channel list (phone: filter chips, TV: category rail), per-playlist filter, now/next programme on every row, empty states that tell "still loading" from "nothing imported". |
| Player | Media3/ExoPlayer with an attempt ladder (HLS → MPEG-TS → sniff) and a readable error screen with Retry. Aspect ratio Fit/Stretch/Zoom, info overlay, in-player channel list, zapping. |
| Zapping | Previous/next channel from the overlay, from D-pad Up/Down and from the Channel±/Media keys on a TV remote. Zapping stays inside the list you were browsing and replaces the current channel instead of stacking screens. |
| Guide | XMLTV grid (channels as rows, one scroll for the whole grid), opens scrolled to "now" with live progress, day picker, manual "Sync guide". |
| EPG import | Streaming parser: gzip and BOM aware, imports in batches, keeps a configurable window of days. |
| Search | Channels via paged SQL queries plus programmes via a JOIN; a programme hit opens the channel at that point. |
| Background sync | WorkManager: periodic playlist refresh, periodic EPG sync, one-off refresh from the UI, and a stale-data refresh when the app starts. |
| Settings | Theme (dark/light/system), hardware decoding, buffer size, audio language, User-Agent, Xtream output format (TS/HLS), refresh interval, EPG days. |
| Android TV | Leanback launcher entry plus banner, focus-driven D-pad navigation, navigation rail instead of a bottom bar. |

## Not in this slice

Planned next, in rough order: VOD and series browsing (the channels are already
imported, the screens are not), per-channel EPG mapping UI, favourites and
reminders, then recording/timeshift, profiles and parental PIN, Stalker portals,
backup/restore, Chromecast and VPN. Local playlist **files** are also out: the
add-playlist screen accepts links (`http`/`https`) only.

## Architecture

| Topic | Decision |
|-------|----------|
| Modules | Single `:app` module. Packages split by feature (`feature/live`, `feature/player`, …) over shared `core/{data,player,ui,work,di}`. |
| Models | Room entities are the domain models. Avoids a mapping layer that would only add noise at this size. |
| Streams | Stable `uid` per stream (URL + name), so a refresh deduplicates instead of duplicating. `sortIndex` is assigned at import and is the zapping order. |
| EPG keys | Programmes are tied to the raw XMLTV channel id through `Stream.epgKey`, so the grid does not depend on tvg names matching channel names. |
| Parsers | Hand-written: a streaming M3U reader with charset sniffing, and a SAX XMLTV reader with gzip/BOM sniffing that flushes in batches. |
| Xtream | Defensive `JsonElement` parsing (panels lie about types), base64 titles decoded, live URLs built at import time. |
| Player | `IptvPlayer` wraps ExoPlayer and retries across container guesses; buffer/decode/audio settings come from DataStore. |
| Navigation | One `NavHost` with type-safe `@Serializable` routes. The bottom bar / rail is a sibling of the `NavHost`, so hiding the chrome never rebuilds the back stack. |
| DI | Hilt, with `SyncScheduler` as the single place that decides when background work runs. |

## Testing

- `./gradlew :app:testDebugUnitTest` — 23 unit tests covering the M3U parser
  (header attributes such as `url-tvg`, `#EXTGRP`, `#EXTVLCOPT`, charset
  fallbacks) and the XMLTV parser (BOM/gzip, timestamp offsets, entity handling,
  malformed programmes).
- Manual device testing runs against a local fixture: an M3U plus a `guide.xml`
  served over HTTP (`python3 -m http.server`) and reached from the phone with
  `adb reverse tcp:8000 tcp:8000`. The fixture includes a local MPEG-TS channel,
  an HLS channel and a 404 channel, so playback, error handling and zapping are
  all exercised.

## Conventions

- Conventional Commits, no AI attribution in messages.
- Code, comments and UI strings in English.
- Room schemas are committed under `app/schemas/`.

## Next step

VOD and series: import already tags streams with their kind, so the next slice is
`feature/vod` and `feature/series` on top of the existing catalog queries.
