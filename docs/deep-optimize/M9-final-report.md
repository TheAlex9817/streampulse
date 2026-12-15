# Deep Optimize — Milestone 9: Final Report

**Task**: T10 (deep-optimize Milestone 9 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `4988555` (Milestone 8 — polish)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**References**: `docs/deep-optimize/M1-map.md` through `M8-polish.md`

## 1. Goal

Close the deep-optimize pass on StreamPulse (Jetpack Compose + Media3 IPTV
player for Android phone and TV) with a single report covering measured
performance baseline -> final, LOC before -> after, dependencies from -> to,
every fixed bug with its RED/GREEN test, accepted/rejected subagent units, the
pending architecture proposal, and everything not done or not verified.

No production source, test source, schema, persisted format, public API or
dependency was changed in this milestone. The only new file is this report.

## 2. Milestone history

| Milestone | Commit | Result |
|-----------|--------|--------|
| M1 Map | `e1f6f1d` | Read-only map of hot paths, coupling, tests and LOC baseline |
| M2 Baseline | `b7ca11d` | Test + benchmark harness baseline (479 tests green) |
| M3 Deps | `1dbef01` | Full dependency inventory; all already latest stable |
| M4 Bugs | `d1517bd` | 10 correctness bugs fixed, each RED -> GREEN |
| M4b Bugs follow-up | `570bcc7` | XMLTV channel-count finding F4 verified not reproducible; regression test added |
| M5 Simplify | `1b74908` | Dead code and duplicated helpers removed/consolidated |
| M6 Performance | `8187aaa` | Measured hot-path optimizations (paging, parsers, zapping cache) |
| M7 Rethink | `3dcf002` | Architecture proposal only, awaiting operator approval |
| M8 Polish | `4988555` | README drift, types, dead error state, KDoc for M4–M6 behaviour |
| M9 Report | this commit | Final report; no code changes |

## 3. Final verification (run in this milestone)

### 3.1 Full unit suite

Exact command:

```bash
./gradlew testDebugUnitTest --offline --rerun-tasks
```

Result: **BUILD SUCCESSFUL in 1m 26s**, 77 actionable tasks, 77 executed.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 17 | 48 | 0 | 0 | 0 |
| `:core` | 97 | 467 | 0 | 0 | 0 |
| **Total** | **114** | **515** | **0** | **0** | **0** |

Baseline (M2): 100 classes / 479 tests. Delta: **+14 classes, +36 tests**.
All added tests are unit/characterization/benchmark tests; no test was deleted
and no production test was skipped.

### 3.2 Final benchmark harness

Exact command (same fixed fixtures, JVM and harness as M2/M6):

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*CoreBenchmarks*' --tests '*RoomBenchmarks*' \
  -i --rerun-tasks --offline
```

Result: **BUILD SUCCESSFUL in 48s**. All rows: `runs = 5`, `warmup = 2`
except `epg import 20k append+swap` (`warmup = 1`). Median and population
variance (`var`, ms²) are reported by `Bench.measure`.

| Benchmark | M2 baseline median (var ms²) | M9 final median (var ms²) |
|-----------|------------------------------:|--------------------------:|
| m3u 15k channels | 34.29 (3.08) | 43.43 (57.36) |
| xmltv 40k programmes | 48.73 (101.58) | 56.23 (21.25) |
| xmltv parseXmltvTime 100k | 12.21 (0.21)¹ | 11.16 (0.00) |
| quality estimate 20k names | 53.08 (195.36)¹ | 3.53 (196.17) |
| enigma2 15k services (isolated) | 27.33 (25.66)¹ | 25.21 (25.54)² |
| timeshift ring 64 segments | 3.64 (0.04) | 4.21 (0.04) |
| memory store 100 × 512KB | 0.14 (0.01) | 0.20 (0.01) |
| cut 32MB one copy | 4.77 (1.94) | 7.18 (1.57) |
| cut 32MB triple copy | 12.36 (4.66) | 12.01 (5.02) |
| catalog streamsOfPlaylist 20k | 176.27 (45.87) | 200.82 (399.20) |
| catalog paging first page 20k | 45.95 (156.65) | 47.69 (24.44) |
| catalog paging quality 20k | 711.95 (121.06) | 208.59 (4.18) |
| catalog paging search HD 20k | 30.81 (0.09) | 30.22 (0.23) |
| zapping streamsOfPlaylist+scan 20k | 170.46 (14.27) | 179.75 (32.49) |
| zapping findByNumber scan 20k (in-memory) | 1.85 (0.62) | 1.14 (0.93) |
| zapping next indexOfFirst 20k (in-memory) | 1.08 (0.00) | 1.08 (0.01) |
| zapping neighbours DAO 20k | 17.57 (54.00) | 17.59 (3.46) |
| catalog import 20k streams | 1,078.08 (846.49) | 1,171.81 (931.01) |
| epg observeNowPlaying 20k | 1.85 (0.12) | 2.61 (0.17) |
| epg upcoming nowNext 20k | 0.54 (0.01) | 0.71 (0.00) |
| epg currentProgram 20k | 0.47 (0.02) | 0.84 (0.12) |
| epg import 20k append+swap | 584.34 (695.38) | 612.34 (336.52) |

¹ Not present in the M2 table; baseline value is the pre-change measurement
recorded in `M6-performance.md` immediately before the M6 fix. The
`enigma2` row is the isolated-run median from M6 (three fresh Gradle processes
per side); M6 full-class medians were 23.64 before and 22.88 after.

² M9 `enigma2 15k services` was measured inside the full benchmark class, not
isolated; the M6 isolated post-fix median was 20.58 (var 17.29). Compare the
M6 isolated pair for the optimization claim.

**Reading the table.** This machine shows large run-to-run spread on untouched
paths (for example `cut 32MB one copy`, `m3u 15k channels`,
`catalog streamsOfPlaylist 20k`, `quality estimate` variance). Unchanged rows
must not be cited as gains or regressions from the M2/M9 snapshot alone.
The actual before/after optimization evidence is the same-session paired
measurement in M6:

| Optimized path | M6 before median (var ms²) | M6 after median (var ms²) | Measured delta |
|----------------|----------------------------:|---------------------------:|----------------|
| catalog paging quality 20k | 683.44 (170.59) | 222.94 (4.48) | **3.07× faster (-67.4%)** |
| quality estimate 20k names | 53.08 (195.36) | 3.11 (108.24) | **17.1× faster (-94.1%)** |
| xmltv parseXmltvTime 100k | 12.21 (0.21) | 11.02 (0.03) | **-9.7%** |
| xmltv 40k programmes | 60.04 (154.84) | 49.45 (103.64) | **-17.6%** |
| enigma2 15k services (isolated) | 27.33 (25.66) | 20.58 (17.29) | **-24.7%** |

The M9 rerun confirms the retained wins against the M2 baseline on the primary
rows (`catalog paging quality 20k` 711.95 -> 208.59, `quality estimate 20k`
53.08 -> 3.53, `xmltv parseXmltvTime 100k` 12.21 -> 11.16) while the unchanged
paths show only expected host/JIT noise.

**Not benchmarked end-to-end.** The M6 zapping cache (`PlayerViewModel` reuses
the cached playlist channel list instead of calling `catalog.channelsOf` on
every zap) is pinned by `PlayerViewModelZappingTest`, and its component basis
is the harness gap between `catalog streamsOfPlaylist 20k` (~180–201 ms) and
in-memory selection (~1–2 ms). There is no app-level `PlayerViewModel`
before/after benchmark, so no end-to-end millisecond speedup is claimed here.
Compose-only changes (`PosterCard`/`HeroBanner` remembered requests,
`PlayerScreen` picker laziness, `LiveTvScreen` duplicate lookups) also have no
device or Compose benchmark in this repo; they are covered by compilation and
the existing suite only.

## 4. LOC before -> after (Kotlin only, excluding `build/`)

Command:

```bash
find app/src core/src -name '*.kt' | xargs wc -l
```

| Surface | M1 baseline files / lines | M9 final files / lines | Delta |
|---------|--------------------------:|-----------------------:|------:|
| `app/src/main` | 50 / 15,915 | 53 / 15,840 | +3 files, **-75 lines** |
| `core/src/main` | 164 / 15,982 | 164 / 16,229 | 0 files, +247 lines |
| **Main total** | **214 / 31,897** | **217 / 32,069** | **+3 files, +172 lines (+0.5%)** |
| `app/src/test` | 10 / 722 | 18 / 1,428 | +8 files, +706 lines |
| `core/src/test` | 89 / 6,462 | 100 / 7,929 | +11 files, +1,467 lines |
| **Test total** | **99 / 7,184** | **118 / 9,357** | **+19 files, +2,173 lines** |
| **Grand total** | **313 / 39,081** | **335 / 41,426** | **+22 files, +2,345 lines** |

M2 baseline after adding the shared benchmark harness was 101 test files /
7,471 test lines (315 files / 39,368 lines grand total).

Milestone main-code trend: M4 added correctness fixes (+129), M5 removed 120
lines of dead/duplicated code, M6 added measured hot-path code and comments
(+138), M7 changed no source, M8 added comments/KDoc and README corrections
(+25). Net production growth is +172 lines, mostly parser math/UTF-8 handling,
the cached zapping path and the tests' behavior-preserving helpers; the
simplification pass did not reach the aspirational "half the code" target
because the codebase already had broad behavior coverage and several apparent
duplications were rejected as behavior-changing (see §8).

## 5. Dependencies from -> to

Inventory sources: `gradle/libs.versions.toml`, both module build files, root
build file and `gradle/wrapper/gradle-wrapper.properties`. No lockfile exists.
Every direct dependency and plugin was checked against Google Maven, Maven
Central and the Gradle version service; **all were already at the latest
stable version, so from == to for every entry and no dependency-upgrade commit
was needed.**

| Group | Coordinates | From | To | Action / skipped reason |
|-------|-------------|------|----|-------------------------|
| Build plugins | AGP | 9.5.3 | 9.5.3 | None; newer 9.6.0-alpha07…09 are pre-release |
| Build plugins | Kotlin Gradle plugin | 2.5.0 | 2.5.0 | None; 2.5.0-Beta2/RC/RC2 skipped |
| Build plugins | KSP | 2.3.15 | 2.3.15 | None; latest stable on Maven Central (Google Maven copy is stale) |
| Build plugins / DI | Hilt | 2.61 | 2.61 | None; latest stable |
| DI | Hilt navigation/work/compiler | 1.4.0 | 1.4.0 | None; 1.4.0-alpha/beta/rc skipped |
| Runtime | Compose BOM | 2026.12.00 | 2026.12.00 | None; latest stable |
| Runtime | Material3 adaptive navigation suite | 1.5.0 | 1.5.0 | None; rc/alpha skipped |
| Runtime | core-ktx | 1.19.1 | 1.19.1 | None; alpha/rc skipped |
| Runtime | activity-compose | 1.13.0 | 1.13.0 | None; 1.14.0-alpha skipped |
| Runtime | Lifecycle | 2.11.1 | 2.11.1 | None; 2.12.0-alpha skipped |
| Runtime | Navigation Compose | 2.10.2 | 2.10.2 | None; latest stable |
| Runtime | Room | 2.8.5 | 2.8.5 | None; latest stable |
| Runtime | desugar_jdk_libs | 2.1.5 | 2.1.5 | None; latest stable |
| Runtime | Media3 | 1.11.1 | 1.11.1 | None; 1.12.0-alpha/beta/rc skipped |
| Runtime | WorkManager | 2.12.0 | 2.12.0 | None; alpha/beta/rc skipped |
| Runtime | DataStore | 1.3.0 | 1.3.0 | None; alpha/rc skipped |
| Runtime | Paging | 3.5.3 | 3.5.3 | None; 3.6.0-alpha01 skipped |
| Runtime | kotlinx-coroutines | 1.11.0 | 1.11.0 | None; rc skipped |
| Runtime | kotlinx-serialization-json | 1.13.0 | 1.13.0 | None; latest stable |
| Runtime | OkHttp / MockWebServer / TLS | 5.5.1 | 5.5.1 | None; latest stable |
| Runtime | Coil 3 | 3.7.0 | 3.7.0 | None; latest stable |
| Runtime | ZXing core | 3.5.4 | 3.5.4 | None; latest stable |
| Runtime | tv-material | 1.1.0 | 1.1.0 | None; alpha/beta/rc skipped |
| Runtime | tvprovider | 1.1.0 | 1.1.0 | None; alpha/beta skipped |
| Runtime | mediarouter | 1.9.0 | 1.9.0 | None; alpha/beta/rc skipped |
| Runtime | play-services-cast-framework | 23.0.0 | 23.0.0 | None; latest stable |
| Test | JUnit 4 | 4.13.2 | 4.13.2 | None; beta/rc skipped |
| Test | androidx.test.ext:junit | 1.3.0 | 1.3.0 | None; alpha skipped |
| Test | Espresso | 3.7.0 | 3.7.0 | None; alpha skipped |
| Test | Robolectric | 4.18.1 | 4.18.1 | None; beta skipped |
| Test | androidx.test:core | 1.7.0 | 1.7.0 | None; alpha skipped |
| Build tool | Gradle wrapper | 9.9.4 | 9.9.4 | None; upstream `current: true` |

No EOL/unmaintained direct dependencies were found, no lockfile needed
hand-editing, and no upgrade was mixed with optimization. Full per-package
pre-release lists are in `M3-deps.md`.

## 6. Bugs fixed with RED -> GREEN tests

No database schema/migration, backup JSON, playlist/EPG format, security/auth
contract or existing public signature was changed. Additive DAO/repository
overloads and internal helpers are listed in `M4-bugs.md`.

Targeted RED commands (before fixes; failures are assertion/exception failures
from production behavior, not compile errors):

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*FavouriteRepositoryTest*' --tests '*SyncWorkersTest*' \
  --tests '*EpgImporterTest*' --tests '*BackupRestoreTest*' \
  --tests '*TimeshiftProxyTest*' --tests '*IptvPlayerSoftwareDecoderTest*' \
  --tests '*EpgStagingTest*' --offline
# 20 tests completed, 15 failed

./gradlew :app:testDebugUnitTest \
  --tests '*LiveTvViewModelResumeTest*' \
  --tests '*PlayerViewModelEpisodeTest*' \
  --tests '*MultiviewViewModelObserverTest*' --offline
# 3 tests completed, 3 failed
```

(`BackupRestoreTest` separately RED: `2 tests completed, 2 failed`, after a
test-fixture return-type fix; no production change was involved.)

| # | Bug | Fix | RED evidence (test) | GREEN test(s) |
|---|-----|-----|---------------------|---------------|
| 1 | Favourites ignored `kind` in runtime toggle/set/delete; live and movie with same uid collided | Kind-aware DAO lookup/delete and repository operations using `stream.kind`; old signatures kept as overloads | `FavouriteRepositoryTest`: 4 failures (`toggling the live favourite does not delete the movie one`, `toggling a movie leaves the live favourite with the same uid`, `removing a movie favourite keeps the live one`, `kind-aware observe keeps the two rows apart`) | `FavouriteRepositoryTest` (4 tests) green |
| 2 | `RefreshPlaylistsWorker` compared failures to all playlists (disabled ones disabled retry) and ignored `epg.sync` failures | Track attempted playlist ids; count guide-sync failure against its playlist; retry only when every attempted playlist failed | `SyncWorkersTest`: 3 failures (`all failing enabled playlists retry even when a disabled one exists`, `a guide sync failure counts towards the worker retry`, `an on-demand refresh syncs the guide of a disabled playlist`) | `SyncWorkersTest` (4 tests) green |
| 3 | On-demand guide sync skipped disabled playlists in both workers | Target-id lookups use `playlist(id)` after explicit request; periodic path still uses enabled playlists only | `SyncWorkersTest`: `an on-demand guide sync reaches a disabled playlist` failed | `SyncWorkersTest` (4 tests) green |
| 4 | EPG multi-source sync: failed source could leave staged rows in swap; primary 304 + extra loaded wiped primary; validators stored before swap; duplicate keys rolled back swap | Per-source staging watermark + `discardAfter`/buffer clear on failure; `merge` on primary 304; validators applied only after successful swap/merge; `INSERT OR REPLACE`; staging `mark/discardAfter/merge` helpers | `EpgImporterTest`: 4 failures (`duplicate programme keys do not roll back the swap` with `SQLiteConstraintException`, `rows parsed from a failed source are not swapped in`, `a 304 primary keeps its guide when an extra source loads`, `a guide that was not swapped keeps the previous validator`) | `EpgImporterTest` (5 tests) + existing `EpgStagingTest` green |
| 5 | Backup restore always wiped watch history (even without profiles) and profile/playlist/favourite/reminder replacement was not atomic | Clear history only when profiles are replaced; move replacement, guarded clear, old-playlist cleanup and restore into one Room transaction | `BackupRestoreTest`: 2 failures (`a restore that fails while replacing profiles leaves the old profile list`, `a settings-only restore keeps the device watch history`) | `BackupRestoreTest` (2 tests) green |
| 6 | Live TV ran two resume effects with independent flags, opening the last channel twice | One shared resume gate in `LiveTvViewModel` (`streamToResume` delegates) and one `LaunchedEffect` in `LiveTvScreen` | `LiveTvViewModelResumeTest > the resume channel is offered exactly once` failed | `LiveTvViewModelResumeTest` green |
| 7 | Episode switch left previous live `_stream` and did not cancel EPG/channel-list/stats jobs; unguarded series metadata | Clear `_stream`, cancel stale jobs, guard metadata by target id with cancellable job | `PlayerViewModelEpisodeTest > switching to an episode clears the previous live stream` failed | `PlayerViewModelEpisodeTest` green |
| 8 | Replacing the active Multiview tile kept observing the released player | Call `setActive(target)` when the replaced tile is active | `MultiviewViewModelObserverTest > replacing the active tile observes the new player` failed | `MultiviewViewModelObserverTest` green |
| 9 | Per-channel `forceSoftwareDecoder` was overwritten by nested `play(url, ...)` | Shared private `playInternal` with resolved `useSoftwareOnly`; public overloads preserved | `IptvPlayerSoftwareDecoderTest > a channel forcing software decoding keeps the flag after play` failed | `IptvPlayerSoftwareDecoderTest` (2 tests) green |
| 10 | `TimeshiftProxy.start()` called `stop()`, leaving `LiveWindowMachine` permanently `Stopped`; refused upstream returned 503 instead of redirect | Added `LiveWindowMachine.onStarted()` and call after `stop()`; refused upstream redirects to real stream; stopped sessions still cannot be revived | `TimeshiftProxyTest > a refused upstream after start redirects to the real stream` failed | `TimeshiftProxyTest` + existing `LiveWindowMachineTest` green |
| F4 | M1 finding claimed `XmltvParser` counted each `<channel>` twice | **Not reproducible at HEAD**: only one `channelCount++` at `XmltvParser.kt:130`; no production fix required | No fabricated RED; parser was already correct | Added regression `XmltvParserTest > counts each channel element exactly once`; targeted run `13 tests, 0 failures`; full suite 501 green |

GREEN targeted commands after M4:

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*FavouriteRepositoryTest*' --tests '*SyncWorkersTest*' \
  --tests '*EpgImporterTest*' --tests '*BackupRestoreTest*' \
  --tests '*TimeshiftProxyTest*' --tests '*IptvPlayerSoftwareDecoderTest*' \
  --tests '*EpgStagingTest*' --tests '*LiveWindowMachineTest*' --offline
# BUILD SUCCESSFUL in 56s

./gradlew :app:testDebugUnitTest \
  --tests '*LiveTvViewModelResumeTest*' \
  --tests '*PlayerViewModelEpisodeTest*' \
  --tests '*MultiviewViewModelObserverTest*' --offline
# BUILD SUCCESSFUL in 1m 17s
```

M4 added 21 tests (18 core + 3 app), M4b added 1 regression test, M5 added 6
characterization tests (`FilterPillTest` 2, `ChannelPickerDialogTest` 1,
`LanHttpTest` 3) before rewiring, and M6 added 8 tests
(`CatalogPagingOrderTest` 3, XMLTV timestamp equivalence test +1, benchmark
rows +3, `PlayerViewModelZappingTest` +1). M8 added no tests because it only
polished already-pinned behavior.

## 7. Simplify and polish outcome

- M5 removed dead declarations (`LiveTvViewModel.currentProgram`,
  `MultiviewScreen.focusedSlot`, `ReminderWorker.playUri`,
  `AppShell.DOCK_MIN_WIDTH_DP`), consolidated `FilterPill`,
  `ChannelPickerDialog`, `LanHttp.lanToken()`/`bindLanSocket()` and
  `TimeFormat.relativeDay()`, removed duplicate/unused imports, and rewired
  `PlaylistImporter` to use `catchupDaysOf` (main code -120 lines, tests +148
  lines for characterization tests).
- M8 corrected README drift (module layout, SDK 37.2, test count/scope,
  schemas path, favourite key, local file support, pending roadmap) and
  tightened types/dead state/KDoc in `RefreshPlaylistsWorker`, `EpgSyncWorker`,
  `EpgImporter`, `EpgStaging`, `CatalogDao`, `LiveTvViewModel`/`LiveTvScreen`.
- M6 also fixed a statement leak in `EpgStaging.append` (closes the compiled
  `SQLiteStatement` in `finally`) with no performance claim.

## 8. Subagent units accepted / rejected

Recorded subagent units:

- **Accepted — M1 Map (3 read-only explore subagents)**: data/import surface,
  app UI/zapping surface and playback/tests surface; consolidated into
  `M1-map.md`.
- **No other subagent unit is recorded in M2–M8**: write edits were applied
  inline/sequentially by the parent, and no disjoint-surface write-subagent
  unit was accepted or rejected.

Rejected / reverted non-subagent work units (kept for the decision record):

- **M6 reverted**: `M3uParser.parseExtInf` specialized attribute parser —
  measured 37.60 -> 36.52 ms (~3%, inside variance) for ~100 added lines;
  rejected under the `<5%` gain + complexity gate.
- **M5 intentionally not merged**: `GuidePill`/`LayoutPill`/`SeasonPill` into
  `FilterPill` (different focus/visual contracts), HTTP server request loops
  across LAN/editor/timeshift/remote servers (different headers/status/socket
  ownership), `RecordingManager` vs `ScheduledRecordingWorker` download loops
  (different cancellation/flush semantics), and `SearchViewModel` paged-flow
  repetition (no behavior test yet; test-first rule).
- **M7 alternatives rejected**: full rewrite in a new module/framework, dropping
  the loopback timeshift proxy, moving staging to a separate SQLite file,
  bundling `androidx.sqlite` for UPSERT/`UPDATE FROM`, moving imports into
  WorkManager only, and Compose Multiplatform/KMP core.

## 9. Pending proposal (not implemented)

`docs/deep-optimize/M7-rethink.md` is proposal-only and awaits explicit
operator approval; no part of it was implemented.

- **Adopt first (format-neutral, public-API-neutral):** Phases 0–3 — write
  characterization tests for importer/EPG/zapping first; move import network/
  parse off the write transaction with staged apply; narrow provider-only diff
  writes (and stable provider order only with a measured fixture + migration
  plan); EPG Level A channel-scoped activation/transactional prune.
- **Separate approval, larger:** Phase 4 — app-scoped playback session,
  single hoisted `NavHost`, owner token for the global `PlaybackHandle`.
- **Deferred until a device/instrumented harness exists:** Phase 5 — timeshift
  session isolation, keyframe-aligned segments, proxy/ladder/Cast fixes.
- **Requires explicit schema/persisted-format approval:** Phase 6 — EPG
  generation pointer, staging index and stable provider order (schema v29),
  plus the candidate indexes listed in M1.

## 10. Not done / not verified

- **No architecture rebuild implemented**: all M7 phases remain pending
  approval; the global `PlaybackHandle`, nav-entry-scoped players, shared
  timeshift cache directory and import-in-transaction shape are unchanged.
- **Schema/index optimizations not done**: missing indexes, staging index,
  generation pointer and stable order would change the persisted database
  schema, which the task forbids without explicit approval.
- **SQLite-bound import/EPG paths left untouched**: `catalog import 20k`
  (~1.17 s final) and `epg import 20k append+swap` (~612 ms final) remain
  insert/swap bound; `observeNowPlaying` still selects full rows.
- **Compose/device behavior not measured**: no macrobenchmark module or device
  run exists; Compose UI improvements (remembered image requests, picker
  laziness, duplicate EPG lookups) have compile/unit coverage only.
- **Zapping cache lacks an app-level before/after benchmark**: component
  selection costs (~1–2 ms) and behavior test exist; no end-to-end
  `PlayerViewModel` benchmark was built.
- **Remaining M1 findings not addressed**: MED/LOW playback/timeshift issues
  beyond the fixed bugs, remote server concurrency/leak items, recording
  flush/cancel cleanup, editor server full scans, guide Main-thread work,
  AdaptiveLoadControl/AudioDelay issues and LOW allocations elsewhere remain
  as recorded in `M1-map.md`; they were outside the accepted bug batches.
- **M8 no-change benchmark is not an optimization result**; only the M6
  paired measurements and the M9 verification rerun are reported above.
- **Unit tests and JVM benchmarks only**: no instrumented tests, no device/TV
  playback test, no network/provider integration test and no release-build
  measurement were run in this pass.
