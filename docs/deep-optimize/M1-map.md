# Deep Optimize — Milestone 1: Map

**Task**: T1 (deep-optimize Milestone 1 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `75c0ee062d63a493872d7cd5f5c7d425430fa311`
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Method**: read-only exploration of `app/` and `core/` by three parallel explore
agents (data/import, app UI/zapping, playback/tests), plus direct LOC/test
measurements. No source files were modified in this milestone.

## 1. Goal

Optimize StreamPulse — a Jetpack Compose + Media3 IPTV player for Android phone
and TV — toward a top-tier IPTV player (fast zapping on 20k channels, lean and
correct hot paths), with every change backed by tests and measured benchmarks:

1. Find edge cases and logic bugs; pin each with a failing test, then fix it.
2. Cut code while preserving functionality, guarded by tests.
3. Improve performance, proven by before/after benchmarks.
4. Re-evaluate the design and propose a better one where it exists.

Priority: correctness > preserved functionality > simplicity > performance.

## 2. Environment and exact commands

| Item | Value |
|------|-------|
| JDK | OpenJDK 27.0.1.0.3 (Homebrew), Java toolchain target 17 |
| Gradle | 9.9.4 (wrapper), Kotlin 2.4.21 embedded, project Kotlin 2.5.0 |
| Android compileSdk | 37.2 (`compileSdkMinor = 2`), minSdk 26, targetSdk 37 |
| App module tests (required green) | `./gradlew :app:testDebugUnitTest` |
| Core module tests | `./gradlew :core:testDebugUnitTest` |
| CI-equivalent full unit test command | `./gradlew testDebugUnitTest` |
| Benchmark harness | `./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' -i` |
| Release build (reference) | `./gradlew :app:assembleRelease` |

### Verified for this milestone

- `./gradlew :app:testDebugUnitTest` → **BUILD SUCCESSFUL**, `app`: **38 tests,
  0 failures, 0 errors, 0 skipped** (10 test classes).
- `./gradlew :core:testDebugUnitTest` → **BUILD SUCCESSFUL**, `core`: **439 tests,
  0 failures, 0 errors, 0 skipped** (89 test classes + `CoreBenchmarks`).
- Working tree clean before commit; no source edits.

### Module/dependency shape

- Modules: `:app` (application) depends on `:core` (Android library).
- Main stack: AGP 9.5.3, Kotlin 2.5.0, KSP 2.3.15, Hilt 2.61,
  Compose BOM 2026.12.00, Media3 1.11.1, Room 2.8.5, Paging 3.5.3,
  WorkManager 2.12.0, OkHttp 5.5.1, Coil 3.7.0, DataStore 1.3.0,
  kotlinx-serialization 1.13.0, Robolectric 4.18.1.
- Room schemas are committed in `core/schemas/com.iptvplayer.core.data.local.AppDatabase/`
  (v1..v28). Persisted schema/format changes require explicit operator approval.
- Test deps: JUnit4, Robolectric (with merged resources), Room testing,
  Compose `ui-test-junit4`, coroutines-test, MockWebServer, OkHttp TLS.

## 3. LOC baseline (Kotlin only, excluding `build/`)

Command:

```bash
find app/src core/src -name '*.kt' | xargs wc -l
```

| Surface | Files | Lines |
|---------|------:|------:|
| `app/src/main` | 50 | 15,915 |
| `core/src/main` | 164 | 15,982 |
| **Main total** | **214** | **31,897** |
| `app/src/test` | 10 | 722 |
| `core/src/test` | 89 | 6,462 |
| **Test total** | **99** | **7,184** |
| **Grand total** | **313** | **39,081** |

Tracked repo files: 386. Non-Kotlin source assets under `app/src` and
`core/src`: manifest 1, XML resources 11, fonts 4, raw license files 3, drawable
webp 1, logo TSV 1.

### Main lines by package

**`:app` (`app/src/main/java/com/iptvplayer`)**

| Lines | Files | Package |
|------:|------:|---------|
| 3,797 | 3 | `feature/player` |
| 2,094 | 5 | `feature/live` |
| 1,841 | 2 | `feature/settings` |
| 1,502 | 5 | `feature/playlists` |
| 1,207 | 3 | `feature/multiview` |
| 980 | 2 | `feature/guide` |
| 792 | 6 | `core/ui` (nav, masked text, PIN, QR) |
| 652 | 4 | `feature/series` |
| 637 | 2 | `feature/search` |
| 471 | 1 | `core/editor` |
| 393 | 4 | root (`MainActivity`, `MainViewModel`, `IptvApplication`, `CastOptionsProvider`) |
| 337 | 2 | `feature/remote` |
| 278 | 2 | `feature/profiles` |
| 259 | 2 | `core/playback` |
| 198 | 1 | `core/remote` |
| 154 | 1 | `core/work` |
| 141 | 2 | `core/sync` |
| 133 | 1 | `core/tvhome` |
| 49 | 2 | `feature/movies` |

**`:core` (`core/src/main/java/com/iptvplayer/core`)**

| Lines | Files | Package |
|------:|------:|---------|
| 7,579 | 74 | `data` (models, local Room, parser, importer, repo, remote, backup, prefs, logo) |
| 2,734 | 24 | `player` (Media3 wrapper + timeshift) |
| 2,489 | 17 | `ui` (catalog, components, theme, modifier) |
| 1,056 | 25 | `common` |
| 771 | 7 | `work` |
| 553 | 4 | `remote` |
| 253 | 3 | `cast` |
| 236 | 5 | `di` |
| 153 | 2 | `account` |
| 86 | 1 | `pip` |
| 43 | 1 | `security` |
| 30 | 1 | `reminders` |

### Largest files (main + test)

| Lines | File |
|------:|------|
| 2,414 | `app/src/main/java/com/iptvplayer/feature/player/PlayerScreen.kt` |
| 1,507 | `app/src/main/java/com/iptvplayer/feature/settings/SettingsScreen.kt` |
| 1,065 | `core/src/main/java/com/iptvplayer/core/player/IptvPlayer.kt` |
| 960 | `app/src/main/java/com/iptvplayer/feature/player/PlayerViewModel.kt` |
| 912 | `app/src/main/java/com/iptvplayer/feature/live/LiveTvScreen.kt` |
| 737 | `app/src/main/java/com/iptvplayer/feature/guide/GuideScreen.kt` |
| 723 | `app/src/main/java/com/iptvplayer/feature/multiview/MultiviewScreen.kt` |
| 520 | `app/src/main/java/com/iptvplayer/feature/search/SearchScreen.kt` |
| 510 | `core/src/main/java/com/iptvplayer/core/data/importer/PlaylistImporter.kt` |
| 481 | `app/src/main/java/com/iptvplayer/feature/series/SeriesDetailScreen.kt` |
| 471 | `app/src/main/java/com/iptvplayer/core/editor/ChannelEditorServer.kt` |
| 469 | `core/src/main/java/com/iptvplayer/core/data/local/AppDatabase.kt` |
| 467 | `app/src/main/java/com/iptvplayer/feature/playlists/AddPlaylistScreen.kt` |
| 439 | `core/src/main/java/com/iptvplayer/core/data/backup/BackupManager.kt` |
| 423 | `app/src/main/java/com/iptvplayer/feature/player/FloatingWindows.kt` |
| 408 | `app/src/main/java/com/iptvplayer/feature/playlists/PlaylistsScreen.kt` |
| 388 | `core/src/main/java/com/iptvplayer/core/data/remote/XtreamClient.kt` |
| 379 | `core/src/main/java/com/iptvplayer/core/data/local/dao/CatalogDao.kt` |
| 372 | `app/src/main/java/com/iptvplayer/feature/live/ChannelRow.kt` |
| 363 | `core/src/main/java/com/iptvplayer/core/data/parser/XmltvParser.kt` |

## 4. Hot-path map

### 4.1 20k-channel zapping (Live TV + Player)

| Path | Evidence | Notes / risks |
|------|----------|---------------|
| Live grid root recomposes on every focus move | `app/.../feature/live/LiveTvScreen.kt:118`, `:823-826`; `LiveTvViewModel.kt:274-277` | `lastPosition` collected at root; comment claims only banner recomposes. |
| Per-row duplicate EPG/quality work | `LiveTvScreen.kt:811-821`, `ChannelRow.kt:369-371`, `ChannelQuality.kt:36-39` | `nowPlayingIn` called twice per row; fresh `Regex` in `ChannelQuality.estimate`; map/set updates collected at root. |
| Sources flow recreated during recomposition | `LiveTvScreen.kt:191-193` | `viewModel.sources(stream.id).collectAsStateWithLifecycle` inside root `let`; new Flow per recomposition. |
| Duplicate + dead resume path | `LiveTvViewModel.kt:164-170`, `:179-185`; `LiveTvScreen.kt:131-138`; `SettingsRepository.kt:164` | Two identical resume flows opened by two `LaunchedEffect(Unit)`; `setLastChannel` has no production caller so feature is dead. |
| Jump-to-position effect keyed on focus | `LiveTvScreen.kt:789-797` | Can rerun/scroll while focus moves until `restored` is set. |
| Every zap loads full playlist channels | `PlayerViewModel.kt:810-819`; `CatalogRepository.kt:...`; `CatalogDao.kt:227-228` | `catalog.channelsOf(target.playlistId, target.kind)` then in-memory filter; full 20k-row read per zap. |
| Numeric zap linear scan | `PlayerViewModel.kt:576-581`, `:762` | `channelsOf` + `firstOrNull`/`indexOfFirst`; existing `previousStream`/`nextStream` (`CatalogDao.kt:251-285`) unused and miss hidden/filtered predicates. |
| Zap queue serializes | `PlayerViewModel.kt:753-766`, `:777` | Each keypress launches `switchTo`; lock queues full switches instead of coalescing latest. |
| Picker materializes 20k entries | `PlayerScreen.kt:302-327`, `:2028`, `:752` | Full `channels.map { PickerEntry(...) }` during composition even when overlay closed; `indexOfFirst`/`firstOrNull` scans. |
| 500 ms position poll recomposes root | `PlayerViewModel.kt:901-916`; `PlayerScreen.kt:234-235`, `:212`, `:559-585` | `_position`/`_bufferedPosition` updated unconditionally and collected at root; `AndroidView.update` rewrites player/resize/subtitle every recomposition. |
| Episode switch leaks stale jobs/state | `PlayerViewModel.kt:876-891` | Does not clear `_stream` nor cancel `epgJob`/`channelListJob`; launches series metadata unguarded. |
| Global playback handle coupling | `app/.../core/playback/PlaybackHandle.kt`; `PlayerViewModel.kt:102-117`, `:730-735` | Mutable global singletons capture VM; multiple player entries can overwrite/clear each other. |
| Multiview back-stack player retention | `AppNavHost.kt:62-70`; `MultiviewScreen.kt:130-132`; `MultiviewViewModel.kt:335-339` | Fullscreen navigation keeps Multiview VM alive with up to 9 players + fullscreen player. |
| Multiview active observer staleness | `MultiviewViewModel.kt:239-246`, `:304-316` | Replacing active tile only calls `setActive` when old active is null; observer keeps old released player. |
| Multiview restore/main-thread work | `MultiviewViewModel.kt:149-182`, `:204`, `:241-253` | Sequential per-tile DB reads; eager player creation/play and release on Main. |
| Multiview tiles lack stable keys | `MultiviewScreen.kt:254-297`, `:446-462` | Position-keyed `AndroidView` reuse across different streams; player reassigned every recomposition. |
| Search paging grid recreated | `SearchScreen.kt:158`, `:98-100`; `SearchViewModel.kt:50-84` | `key(itemCount, ...)` destroys grid on each page; three eager `cachedIn` pagers always collected. |
| Guide load on Main + unbounded rows | `GuideViewModel.kt:160-203`, `:49-56`; `GuideScreen.kt:467-494` | Full channel load/group/sort and full day guide in Main coroutine; non-lazy per-row horizontal row of cells; 30s tick recompositions. |
| Logo retry work per row | `ChannelRow.kt:332-337`; `PublicLogoIndex.kt:117-180` | Regex normalization per new row; `providerFailed`/`publicFailed` not saveable; global Coil crossfade enabled (`IptvApplication.kt:153-162`). |
| Navigation shell duplication | `AppShell.kt:100-141`; `MainActivity.kt:56`, `:69-94`, `:123-133`; `MainViewModel.kt:22-27`; `IptvApplication.kt:126-135` | Separate `AppNavHost` per layout branch loses back stack on width change; deep-link intent can retrigger after recreation; root collects full settings and recomposes app. |

### 4.2 Playlist / EPG import and sync

| Path | Evidence | Notes / risks |
|------|----------|---------------|
| Network + parse inside Room write transaction | `core/.../data/importer/PlaylistImporter.kt:67-73`, `:130-205`, `:298-395` | Holds SQLite writer lock across HTTP/M3U/Xtream/Stalker work; nested `withTransaction` at `:298`, `:415`. |
| EPG staging has no per-playlist concurrency guard | `EpgStaging.kt:17-86`; `RefreshPlaylistsWorker.kt:49-56`; `EpgSyncWorker.kt:25-47`; `SyncScheduler.kt:46-110` | Concurrent syncs for same playlist can clear/mix staged rows. On-demand unique work can overlap periodic work (`SyncScheduler.kt:77-93`, `:127-130`). |
| Primary guide wiped on 304 + extra source loaded | `EpgImporter.kt:83-123`, `:155-156`; `EpgStaging.kt:64-70` | Extra source loads unconditionally and triggers swap deleting primary window, inserting only extras. |
| Duplicate EPG key rolls back full swap | `EpgProgram.kt:23-29`; `EpgStagingRow.kt:14-29`; `EpgStaging.kt:71-81` | `epg_programs` unique `(playlistId, xmltvChannelId, startUtc)`; staging has no unique/dedupe and plain `INSERT...SELECT`. |
| Validators stored before swap | `EpgImporter.kt:115-121`, `:156` | Failed later source/swap leaves ETag/Last-Modified claiming current guide. |
| Partial failed-source rows swapped in | `EpgImporter.kt:124-140`, `:155-162` | `failures` non-empty but `programmes > 0` swaps staged rows from failed source too. |
| Prune/count outside swap transaction | `EpgImporter.kt:155-162`; `EpgDao.kt:132-133` | Crash window leaves counters stale; `pruneBefore` is global across playlists. |
| `runBlocking` per parser batch | `EpgImporter.kt:63-72` | Blocks IO thread; cancellation delays; compiled insert statement never closed (`EpgStaging.kt:30-53`). |
| Missing staging index | `EpgStagingRow.kt:14-29` | No index on `epg_staging(playlistId)`; clear/swap scan full staging table. |
| Obsolete EPG DAO paths | `EpgDao.kt:115-129` | `deleteWindowForPlaylist`/`insertPrograms` superseded by raw SQL in `EpgStaging.kt`; drift risk. |
| Expensive paging sort expressions | `CatalogDao.kt:62-104`, `:107-153` | Nested `REPLACE(...)`, `UPPER`, `LIKE` repeated in ORDER BY/tiering/quality; prevents `(playlistId, kind, sortIndex)` index; offset paging re-sorts/skips. |
| Leading-wildcard search scans | `CatalogDao.kt:73`, `:118`, `:165`, `:188`, `:217`; predicate duplicated in `countStreams*` `:155-203` | Full scan every keystroke/filter; title LIKE scan in `EpgDao.searchPrograms` `:81-94` too. |
| Incremental refresh rewrites shifted sortIndex | `PlaylistImporter.kt:326-381`; `CatalogWritePlan.kt:20-39`; `Stream.kt:108` | Any insert/delete shifts all later `sortIndex`, producing thousands of updates/invalidation. |
| Full catalogue copies during import | `PlaylistImporter.kt:169-206`, `:266-303`, `:325-381` | Streaming parser is defeated by in-memory entry list, groupBy, drafts, old rows, incoming map, write plan. |
| Full-table repository loads | `CatalogDao.kt:227-228`, `:364-365`; `CatalogRepository.kt:165-169`; `LogoPackManager.kt:91-100`; `GuideViewModel.kt:172`; `PlayerViewModel.kt:503,579,812`; `ChannelEditorServer.kt:175` | Many consumers fetch all `Stream` columns (25 columns) at once. |
| Missing `streams(streamUrl)` index | `CatalogDao.kt:209-210`; `Stream.kt:78-91` | LAN/remote `streamByUrl` scans 20k rows. |
| `observeNowPlaying` heavy query/map | `EpgDao.kt:19-26`; `EpgRepository.kt:34-39`; `EpgDao.kt:28-34`, `:47-73` | Active-window query lacks leading `(playlistId,endUtc,startUtc)` index and selects full rows/description; maps up to 20k entries each tick; `ticker` cold per collector (`EpgRepository.kt:94-102`). |
| Refresh retry check can never fire | `RefreshPlaylistsWorker.kt:59-60`; `PlaylistRepository.kt:86-96`; `PlaylistDao.kt:31-32` | Compares enabled refresh failures against count of all playlists, so any disabled playlist disables retry. |
| EPG failures ignored by retry | `RefreshPlaylistsWorker.kt:49-57` | Only playlist refresh exceptions recorded in `failures`. |
| On-demand guide sync skips disabled playlist | `RefreshPlaylistsWorker.kt:50`; `EpgSyncWorker.kt:33-35`; `PlaylistRepository.kt:48` | On-demand sync uses `enabled()` filter. |
| Favourites ignore `kind` at runtime | `FavouriteRepository.kt:38-53`; `FavouriteDao.kt:17-18`, `:30-31`; `Favourite.kt:26-32` | Entity key includes `kind`, runtime queries/deletes omit it — live/movie same uid collide; regression of migration 27→28 fix. |
| Missing `favourites(kind)` index | `FavouriteDao.kt:27-28`; `Favourite.kt:26-32` | Kind-only query scans favourites table. |
| Backup restore side effects/non-atomicity | `BackupManager.kt:300-350`, `:317-325`, `:331-341`, `:356-375`, `:379-424` | Unconditional watch-history wipe; nested O(old×new) match loops; per-row insert/settings writes; profile delete loop not transactional. |
| Catalog repository multi-step writes not atomic | `CatalogRepository.kt:141-143`, `:165-169`, `:193-207`; `CatalogDao.kt:377-378` | Read/update/upsert interleave; chunked updates partial on failure; `clearCustomLogoPaths` rewrites all rows. |
| Parser allocation hot spots | `XmltvParser.kt:295-360`, `:48-73`; `M3uParser.kt:288-323`, `:274-281`; `OtcJsonParser.kt:23-38`; `Enigma2Parser.kt:63-81` | `parseXmltvTime` allocates ZoneOffset/LocalDateTime per call (millions); attribute HashMap per `#EXTINF`; OTC reads whole JSON tree instead of streaming; per-char `toByteArray()` in Enigma2 percent decode. |
| Import category N+1 and orphan playlist | `PlaylistImporter.kt:309-345`, `:299-303`, `:74-89`; `CatalogWritePlan.kt:27-38`; `PlaylistRepository.kt:58-77` | Per-category find/insert round trips; override/streams fetched per kind; insert/replace conflict cascades; orphan playlist if process dies before cleanup. |
| Missing/weak indexes | `CatalogDao.kt:41-51`, `:361-369`; `Stream.kt:78-91`; `EpgProgram.kt`; `Favourite.kt`; `EpgStagingRow.kt` | Candidate indices: `streams(streamUrl)`, `(playlistId,kind,categoryId,sortIndex)`, `(playlistId,kind,hidden,sortIndex)`, `streams(showOnTvHome)`, `epg_programs(playlistId,endUtc,startUtc)`, `favourites(kind)`, `epg_staging(playlistId)`, `categories(playlistId,kind,sortIndex)`. Schema changes require approval. |
| Dead code / duplication | `PlaylistImporter.kt:508-510` (`catchupDaysOf`); `LiveTvViewModel.kt:314-315` (`currentProgram`); `GuideScreen.kt:14,17` duplicate imports; `MultiviewScreen.kt:122` (`focusedSlot`); `MultiviewScreen.kt:669-723` vs `FloatingWindows.kt:368-423` picker dialogs | Candidate simplify-milestone items; verify callers by grep before deleting. |

### 4.3 Compose UI / navigation (additional)

- `Channels`/`favouritesUids`/`qualityLabels` root state: `LiveTvScreen.kt:114-118`; duplicate
  filter/count pipelines in `LiveTvViewModel.kt:76-141`.
- Subtitle/background settings mapped separately from same flow:
  `PlayerViewModel.kt:137-147`, `:238-240`, `:558-660`.
- Player zap reads settings/DB per switch: `PlayerViewModel.kt:779`, `:821-834`;
  player construction may run on Main (`PlayerViewModel.kt:893-918`,
  `IptvPlayerFactory.kt:35`).
- Stats writes invalidate paging source: `CatalogDao.kt:62-65`, `:109-110`;
  `StreamStatsRepository.kt:31-49`.
- Guide screen recomposition/linear checks: `GuideScreen.kt:154-161`, `:177-181`,
  `:190-193`, `:216-225`, `:267`, `:332`, `:508`, `:612`.
- App startup background work: `IptvApplication.kt:98-100`, `:114-142`;
  `PublicLogoIndex.kt:44-73`.
- Multiview persistence race and empty init search: `MultiviewViewModel.kt:108-120`,
  `:292-301`, `:326-333`.
- Duplicate filter pills/pickers/debounce: `LiveTvScreen.kt:690`, `SearchScreen.kt:380`,
  `GuideScreen.kt:293`, `MultiviewScreen.kt:593`; `PlayerViewModel.kt:306-313` vs
  `MultiviewViewModel.kt:292-301`.
- Media artwork bypasses URL sanitization in search: `SearchScreen.kt:449-462`.
- MainActivity PiP collectors duplicated: `MainActivity.kt:62-65`, `:71`.

### 4.4 Playback / Media3 / timeshift

Paths under `core/src/main/java/com/iptvplayer/core/player/` unless noted.

| Severity | Path | Evidence | Notes / risks |
|----------|------|----------|---------------|
| HIGH | Per-channel `forceSoftwareDecoder` overwritten | `IptvPlayer.kt:489`, `:493`, `:520`, `:915-921` | `play(Stream...)` sets `softwareOnly = stream.forceSoftwareDecoder \|\| !settings.useHardwareDecoding`, then nested `play(url, ...)` resets `softwareOnly = !settings.useHardwareDecoding`; override never reaches `dynamicSelector()`. |
| HIGH | `TimeshiftProxy.start()` leaves `LiveWindowMachine` permanently `Stopped` | `timeshift/TimeshiftProxy.kt:58-59`, `:129`; `timeshift/LiveWindow.kt:40-50`; `timeshift/TimeshiftServer.kt:95`, `:108` | `start()` calls `stop()` which calls `window.onStopped()` and never resets to `Connecting`; later transitions ignored. Upstream close never yields `ENDLIST`; upstream refusal returns 503 instead of 302 redirect. `LiveWindowMachineTest` enforces `Stopped` terminal but never tests proxy path. |
| MED | Playback ladder/source fallback inert for live proxy | `IptvPlayer.kt:787`, `:210-214`, `:575-583`; `PlaybackLadder.kt:43-51` | With `timeshiftUri != null`, `playbackSource()` returns same loopback URI/MIME on every attempt; alternative URLs never used. `reconnectLive()` rebuilds with `playable.url`, not alternatives. |
| MED | Cast receives loopback proxy URL | `IptvPlayer.kt:252-257`, `:550-565` | With timeshift, `currentMediaItem` is `127.0.0.1` playlist; Chromecast cannot reach it. Original `current?.url` available but unused. |
| MED | Timeshift proxy leak + disk work on main thread | `IptvPlayer.kt:546-565`, `:754`; `TimeshiftProxy.kt:127`; `SegmentStore.kt:63-66` | `startTimeshift` assigns proxy before `runCatching`; exception leaves proxy/server alive. `stop()`/`release()` clear/delete cache dir on caller thread. |
| MED | Shared timeshift cache directory across players | `IptvPlayer.kt:550-555`; `TimeshiftProxy.kt:154-156`; `SegmentStore.kt:44-66` | Hardcoded `cacheDir/timeshift` and `seg_N.ts` names; concurrent live players clear/overwrite each other's files (multiview opts out via `IptvPlayerFactory.kt:33-41`, other paths unguarded). |
| MED | `AdaptiveLoadControl` rebuffer over-count/no decay; hardcoded back buffer | `AdaptiveLoadControl.kt:126-130`, `:108`, `:133-159`; `IptvPlayer.kt:884` | Increments rebuffer counter on every `shouldStartPlayback()` while rebuffering, saturates cap and never resets; deprecated overloads bypass policy; `retainBackBufferFromKeyframe()` returns false despite `setBackBuffer(..., true)`. Only pure `AdaptiveBufferPolicy` tested. |
| MED | `AudioDelayProcessor.onFlush()` discards delay line | `AudioDelay.kt:64-66`, `:49-51`, `:53-59`; `common/PcmDelayLine.kt:40-53` | Flush sets `line = null`; passthrough afterward if Media3 doesn't reconfigure. Two extra PCM copies per callback; modulo per byte in delay ring. |
| MED | Stale reconnect callbacks | `IptvPlayer.kt:198-204`, `:521`, `:575-583`, `:733-749`, `:757` | `onPlayerError()` posts delayed `reconnect` without removing prior pending callback; `play()` removes it, `retry()`/`retryNextSource()`/`reconnectLive()` do not. |
| MED | Regex compiled per card in Compose grids | `ui/catalog/CatalogGridScreen.kt:216`, `:270`, `:314-317`; `player/ChannelQuality.kt:36-40` | `ChannelQuality.estimate()` compiles new `Regex` each call for every visible card/recomposition; `label()` nested `String.format` at `:65-67`. |
| MED | Coil `ImageRequest` rebuilt each recomposition | `ui/components/PosterCard.kt:111-114`, `:89-97`; `ui/components/HeroBanner.kt:107-110`; `ui/modifier/Focus.kt:70-93` | Request builder allocated per card/scroll/focus; `PosterCard` applies duplicate focus/clip chains; `focusRing` owns focus state. |
| MED | `CatalogBrowserViewModel.ensureArtwork()` overlaps loops, O(n²) map copy | `ui/catalog/CatalogBrowserViewModel.kt:67-86` | Each grid emission launches resolver loop; reads settings per poster; `_artwork.update { it + ... }` copies growing map per poster. |
| MED | `RemoteServer` rate limit race + unbounded threads | `core/remote/RemoteServer.kt:28`, `:32`, `:135-139`, `:42-46`, `:51-55`, `:93-101` | `Attempts.count`/`blockedUntil` unsynchronized under concurrent connections; unbounded daemon thread per connection; no client read timeout; unbounded `Content-Length` into char array. |
| MED | Recording flush-per-chunk and cancellation publish race | `core/work/RecordingManager.kt:108-113`, `:122-134`, `:146-151` | `out.flush()` per 64 KiB read; cancel path can rename partial `.part` after `start()` timeout deleted it. Download loop duplicated in `ScheduledRecordingWorker.kt:136-156`. |
| MED | Scheduled recording leaves `RECORDING` row + `.part` on cancel | `core/work/ScheduledRecordingWorker.kt:89`, `:159-160`, `:128-130`, `:164` | `capture()` rethrows `CancellationException` without status cleanup; no `try/finally`. |
| MED | Channel editor full scan per request, negative offset kills server, bind fallback | `app/.../core/editor/ChannelEditorServer.kt:170-190`, `:141`, `:62`, `:33-35`, `:68-81` | Loads all playlists/streams and linear scans every page/keystroke; negative offset throws out of accept loop; fallback binds all interfaces; client sockets no timeout; single-threaded accept. |
| MED | HTTP server parsing/token duplication + socket tracking gaps | `ChannelEditorServer.kt:95-161`, `:282-286`; `app/.../core/sync/LanSync.kt:51-87`, `:97-101`; `TimeshiftServer.kt:58-81`; `RemoteServer.kt:62-121` | Token/HTTP handling duplicated; `stop()` closes only listening socket; `LanSync` token check uses `contains("/$token")` rather than exact path. |
| MED | `TimeshiftServer` per-connection threads + path traversal surface | `timeshift/TimeshiftServer.kt:43-48`, `:58-71`, `:76`, `:113-114`; `timeshift/SegmentStore.kt:54-56` | Unbounded daemon threads, no read timeout; `path.startsWith("seg_")` forwarded to `File(directory, name)` allowing path escape (loopback only); malformed/path cases untested. |
| MED | `TimeshiftProxy` per-segment allocations/eviction coroutines; restart ring state | `TimeshiftProxy.kt:187-195`, `:41`, `:63-73`, `:119-131`; `TimeshiftRing.kt:45`, `:71`; `SegmentLedger.kt:31-33` | `HashSet`/stale list per published segment, coroutine per eviction batch with 10 s sleep; `start()` resets sequence/ledger/store but not ring; `stop()` may leave late orphan write after `clear()`. |
| LOW | Track dedupe drops distinct same-language/label tracks | `IptvPlayer.kt:188-189`, `:620-647`; `:150-190` | `distinctBy { language to label }` discards selectable tracks; per-track-event allocations acceptable. |
| LOW | 1 Hz frame-rate update republishes entire state | `IptvPlayer.kt:332-351` | Whole `PlayerState` copied/emitted each second; may recompose broad collectors. |
| LOW | `prepare()` allocates default `PlayerState` for literal `true` | `IptvPlayer.kt:770-783` | `isLive = PlayerState().isLive` per channel prepare. |
| LOW | Watchdog runs while paused/casting; double state read | `IptvPlayer.kt:419-468`, `:424`, `:439`, `:430-441` | Posts every 2 s forever until release; casting still runs recovery tick work. |
| LOW | `setVideoSharpening()` rebuilds GL effects | `IptvPlayer.kt:706-717` | New effect graph per toggle; normally called once. |
| LOW | Remote/NSD/TV home concurrency and O(n²) | `app/.../core/remote/RemoteControlManager.kt:67-77`, `:83`, `:102`; `core/remote/RemoteDiscovery.kt:149`, `:151-206`, `:89-135`; `app/.../core/tvhome/TvHomePublisher.kt:63`, `:69`, `:90-107` | `runBlocking` DB lookup on server thread; STOP semantic differs from service (`PlaybackService.kt:51`); NSD `resolving`/`registeredName` unsynchronized; `selected.indexOf(stream)` in loop O(n²) + duplicate logo bitmap allocation; `RemoteService.instanceName()` regexes at `:36-37`. |
| LOW | Recording/recording-list/TV sync minor | `RecordingManager.kt:177-185`; `ScheduledRecordingWorker.kt:201-226`; `app/.../core/work/ReminderWorker.kt:95-107` | Synchronous folder scans/sorts; notification channel created per foreground start; cosmetic `run {}` wrapper. |
| LOW | Common helper allocations on hot-ish paths | `common/TmdbQuery.kt:51-53`, `:68-72`; `common/CatchupTemplate.kt:96-101`; `common/TimeFormat.kt:64-81`, `:127-131`; `common/DisplayModeSelector.kt:24-58` | Regex compiled per `normalize()`; `DateTimeFormatter.ofPattern` per catch-up render; duplicated day-label logic and system zone lookup; intermediate list/map/Triple allocations on display-mode selection. |
| LOW | UI primitive per-composition work | `app/.../core/ui/QrImage.kt:26-28`, `:37-46`; `ui/modifier/Focus.kt:36-62`, `:70-94`, `:101-118`; `ui/theme/Type.kt:72-80`; `ui/catalog/CatalogGridScreen.kt:96`, `:100-104`; `ui/components/GeneratedLogo.kt:88-103` | `asImageBitmap()` outside `remember`; per-pixel bitmap setter loop; `Modifier.composed` navigation groups per item in lazy grids; `TextStyle` copy per tag; new lambda/category list per recomposition; multiple allocations in initials. |
| LOW | Dead/duplicated playback declarations | `core/remote/RemoteServer.kt:57`; `timeshift/TimeshiftRing.kt:41`, `:59`; `timeshift/SegmentLedger.kt:35`; `player/HdrFormat.kt:27`; `RecordingManager.kt:103-116` vs `ScheduledRecordingWorker.kt:136-156`; `timeshift/TimeshiftServer.kt:58-81` vs `RemoteServer.kt:62-121` vs `ChannelEditorServer.kt` vs `LanSync.kt`; `TimeFormat.kt:64-81`; `PlaybackService.kt:47-51` vs `RemoteControlManager.kt:100-106`; `EpgSyncWorker.kt:51-53` | Verify callers by grep before any deletion; do not touch public APIs without approval. |
| LOW | Coupling: concrete `IptvPlayer` and settings snapshot | `player/StreamEngine.kt:11-15`; `player/IptvPlayerFactory.kt:33-42`; `app/.../PlayerViewModel.kt:634-644`; `app/.../core/playback/PlaybackHandle.kt:17-40` | `StreamEngine` is tiny interface but UI calls many concrete `IptvPlayer` methods; factory snapshots settings once; only `PlaybackReload` handles `audioDelayMs`/`hardwareDecoding`; global mutable `PlaybackHandle` flows/action closure rely on manual clearing and lack main-thread guard. |

#### Playback test gaps

- No test instantiates `IptvPlayer`, `ExoPlayer`, `IptvPlayerFactory`, `AdaptiveLoadControl`,
  `AudioDelayProcessor`, or `DelayRenderersFactory`; only pure `bufferProfile()` /
  `nextAttemptIndex()` tested in `IptvPlayerProfileTest`. No `media3-test` dependency.
- `TimeshiftProxy.start()` stopped-state bug invisible: `TimeshiftServerTest` injects
  machine callbacks directly; `ProxyStartupMetricsTest` prints timings with no
  assertions and hardcoded sleeps (>8 s).
- No concurrency/race tests for `TimeshiftRing`, `MemorySegmentStore`,
  `DiskSegmentStore`, `TimeshiftProxy` eviction grace/restart isolation.
- Thin work/recording tests: `RecordingManagerTest` only success + HTTP 500; no tests
  for `ScheduledRecordingWorker`, `EpgSyncWorker`, `RefreshPlaylistsWorker`,
  `ReminderWorker.doWork()`, `RecordingScheduler`, `TvHomePublisher`.
- Remote/LAN/editor: no concurrent PIN race, oversized body/header, slow client,
  active-connection stop, pagination/search, negative offset crash, malformed JSON,
  bind fallback, or `LanSyncServer` test.
- Compose tests skeletal (`ComposeHarnessTest` only `EmptyState`/`PillTab`); no
  `PosterCard`, `HeroBanner`, `CatalogGridScreen`, `CatalogBrowserViewModel`,
  `PinDialog`, `QrImage` composition, `AppShell`/`AppNavHost`, theme/fonts/focus tests.
- Benchmarks are non-asserting print harnesses; no Media3/proxy-network/Compose/repository
  benchmark, no JMH/Macrobenchmark/baseline profile.
- Duplicate socket test boilerplate across test files; no shared harness.

## 5. Tests and benchmarks map

### Existing app tests (`app/src/test`, 38 tests / 722 lines)

- `core/editor/ChannelEditorServerTest.kt` — real HTTP server + in-memory Room + repos.
- `core/playback/PlaybackServiceTest.kt` — transport intents/notification contract.
- `core/sync/LanSyncClientTest.kt` — backup payload fetch/error.
- `core/ui/QrImageTest.kt` — QR bitmap geometry/quiet zone.
- `core/work/ReminderNotificationTest.kt` — notification/deep link contract.
- `feature/guide/GuideSlotsTest.kt` — pure slot invariants.
- `feature/multiview/MultiviewLayoutTest.kt`, `MultiviewActiveIndexTest.kt` — layout/index logic.
- `feature/settings/SettingsFieldResolutionTest.kt` — settings fallback.
- `ui/ComposeHarnessTest.kt` — Compose test harness (`EmptyState`, `PillTab` only).

### Existing core tests (`core/src/test`, 439 tests / 6,462 lines)

- 89 test classes across account, cast, common, data (backup, importer,
  local DB/migrations, logo, models, parsers, recording, remote, repos), pip,
  player, timeshift, remote, ui, work.
- Real Room harness via Robolectric: `DatabaseHarnessTest`, `EpgStagingTest`,
  `EpgStagingMigrationTest`, `FavouriteKindMigrationTest`.
- Real HTTP via MockWebServer: Xtream, Stalker, downloads, recordings.
- Benchmarks (not assertions): `core/bench/CoreBenchmarks.kt` and
  `core/bench/BenchmarkTest.kt` cover m3u 15k parse, xmltv 40k parse, timeshift
  ring/memory store/segment cut, and ad-hoc parser micro-benchmarks. No
  repository/DAO/import/zapping benchmark exists yet.

### Coverage gaps (priority for later milestones)

- No direct tests for `PlaylistImporter`, `EpgImporter`, `CatalogRepository`,
  `EpgRepository`, `PlaylistRepository`, `CatalogDao`, `EpgDao`, `PlaylistDao`,
  `RefreshPlaylistsWorker`, `EpgSyncWorker`.
- No tests for 20k-channel paging query plans/indexes, `CatalogWritePlan` sortIndex
  shift fan-out, duplicate incoming uids, or transaction rollback.
- No tests for multi-source EPG (primary 304 + extras), duplicate key swap
  rollback, validator-before-swap, concurrent staging, failed-source partial rows.
- No tests for backup restore integration, settings-only restore not wiping
  watch history, failed restore atomicity.
- No tests for `FavouriteRepository` kind-aware toggle/delete or worker retry with
  disabled playlists / on-demand sync of disabled playlists.
- No tests for `LiveTvViewModel`, `PlayerViewModel` zapping (`switchTo`, `zap`,
  `findByNumber`, episode switch, queue coalescing), `GuideViewModel.load`,
  `SearchViewModel`/screen, `MultiviewViewModel` lifecycle/observer, `AppShell`
  back-stack, `PlaybackHandle` global ownership, deep-link recreation.
- No UI/leak tests for Multiview back-stack player retention, lifecycle pause/resume,
  or channel-list 20k performance.

## 6. Milestone priorities derived from the map

1. **Baseline** (next milestone): run full `testDebugUnitTest`, record all
   numbers, add/extend benchmarks for zapping/repository hotspots as needed;
   record already-red tests (none observed now).
2. **Deps**: inventory held in `gradle/libs.versions.toml`; verify latest stable
   and upgrade in groups (dev -> runtime patch/minor -> majors one at a time)
   with tests + benchmarks per group.
3. **Bugs (RED -> fix -> GREEN)**:
   - favourites ignore `kind` at runtime;
   - refresh worker retry denominator counts disabled playlists;
   - on-demand EPG sync skips disabled playlist;
   - EPG multi-source swap wipes primary on primary-304+extra-loaded;
   - EPG duplicate key rollback / failed-source rows swapped / validators before swap;
   - backup restore watch-history wipe and non-atomic restore;
   - live resume double-open + dead `setLastChannel`;
   - player episode switch stale jobs/state; multiview observer replacement;
   - DAO `neighbours` missing hidden/radio/tag filters (careful with public behavior).
   - Playback-specific bugs from section 4.4 to be filled from playback map.
4. **Simplify**: dead declarations (`catchupDaysOf`, `currentProgram`, `focusedSlot`,
   duplicate imports, duplicate dialog/pill/debounce helpers) after grep-caller
   proof. Aim for substantial LOC reduction without changing behavior.
5. **Performance (measured before/after, same JVM, >=5 runs median/variance)**:
   - EPG/import pipeline: remove network from write transaction, batch/category
     preload, staging index, now-playing query/select columns, swap atomicity
     (respect persisted-format/API constraint; schema changes need approval).
   - Catalog paging: simplify repeated ORDER BY expressions, consider SQL-side
     filters/count reuse, avoid sortIndex rewrite fan-out, ContentObserver invalidation.
   - Zapping: avoid full 20k load per zap, coalesce zap presses, SQL/index lookup
     for numeric zap/neighbours, lazy picker entries and O(1) selection, isolate
     position/state recompositions.
   - Guide/Search: move heavy transforms off Main, bound guide rows/cells, fix
     paging grid key, keep state stable, fix guide query.
   - Playback: from section 4.4.
6. **Rethink**: proposal-only (requires operator approval) — likely streaming import
   pipeline, staged diff writes, EPG generation/swap, timeshift design, UI state
   architecture. Do not implement before approval.
7. **Polish**: naming/errors/types/docs for behavior changed, README test-count
   drift (says 28 tests; actual 38 app + 439 core), duplicate imports/dead code.
8. **Report**: final perf baseline -> final, LOC before -> after, deps, bugs/tests,
   accepted/rejected subagent units, pending proposal, not done/not verified.

## 7. Constraints and guardrails for later milestones

- No public API, persisted format (Room schema/migrations, backup JSON,
  playlist/EPG formats), or security/auth changes without explicit operator
  approval.
- Architecture rethink is proposal-only until approved.
- No new product features/scope creep.
- No performance claim without before/after benchmark in this session.
- Commit each milestone with green tests; keep commits revertible.
- Note: prior `odd/tasks/core-optimization.md` describes earlier work on the
  same codebase (through commit `75c0ee0`). Do not duplicate its completed items;
  current baseline is clean (38 app + 439 core tests green).
