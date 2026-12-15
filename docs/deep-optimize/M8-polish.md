# Deep Optimize — Milestone 8: Polish

**Task**: T9 (deep-optimize Milestone 8 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `3dcf002` (Milestone 7 — architecture rethink proposal)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M1-map.md`, `M4-bugs.md`, `M5-simplify.md`,
`M6-performance.md`, `M7-rethink.md`

## 1. Goal

Polish naming, error handling, types and documentation for behaviour changed in
Milestones 4–6, and repair README/test-count drift and stale references. No
public API, persisted format (Room schema/migration, backup JSON, playlist/EPG
format), security/auth code or feature was changed. No performance claim is
made in this milestone.

## 2. Changes

### 2.1 README drift and stale references (`README.md`)

| Drift | Fix |
|-------|-----|
| "This README describes **slices 1 and 2**" and a "Not in this slice" heading | Describes the app as it stands; section is now "Out of scope" |
| Requirements said Android SDK 36 | `compileSdk 37.2`, matching both module build files |
| Quick path ran `:app:testDebugUnitTest` and claimed 28 tests | Runs `./gradlew testDebugUnitTest` (both modules), now documented as 515 tests in 114 classes at this commit |
| Modules: "Single `:app` module" | `:app` (Compose screens/ViewModels) + `:core` (Room, parsers, playback, WorkManager, shared UI) |
| Testing section covered only the 28 app tests over M3U/XMLTV/Xtream | Full suite scope (parsers, Room/migrations, EPG staging, backup, workers, favourites, player/timeshift, LAN, feature ViewModels) plus the benchmark command |
| Schemas said to live under `app/schemas/` | `core/schemas/` (where `room.schemaLocation` writes them) |
| Favourites said "keyed by uid" | "keyed by `uid` and `kind`", the M4 collision fix |
| "Local playlist files are also out" contradicted the supported Local files row | Removed; the local M3U picker is real (`AddPlaylistScreen` uses `OpenDocument`) |
| "Full DVR ... also out for now" appeared twice | Single sentence in "Out of scope" |
| "Next step" listed search, EPG mapping, favourites, reminders, recording, timeshift and profiles as future work, all already implemented | Points at the pending M7 proposal, CastPlayer verification and the remaining DVR/muxing gaps |

### 2.2 Types and dead error messages for M4–M6 behaviour

| File | Change | Behaviour |
|------|--------|-----------|
| `core/.../work/RefreshPlaylistsWorker.kt` | The failed-playlist map `HashMap<Long, String>` became `HashSet<Long>` of attempted ids that failed. The message strings had no reader (only membership and the "everything failed" check were used), so the dead `"Import failed"` / `"Guide sync failed"` fallbacks were dropped | Identical retry decision: retry only when every attempted playlist failed |
| `core/.../work/EpgSyncWorker.kt` | `allFailed` renamed `everythingFailed` to match the companion worker; retry branch formatted; KDoc now says "every enabled playlist, or the single playlist named in its input data" instead of "every playlist" | No change |
| `core/.../data/importer/EpgImporter.kt` | `ArrayList<Throwable>` became a single `firstFailure: Throwable?`. Only the first failure could ever be thrown (when no source produced anything), so the list was dead bookkeeping. Class KDoc says staging is cleared once before the first source, which is what the code does | Same throw: the first source failure is thrown when `programmes == 0 && notModified == 0` |
| `core/.../data/local/EpgStaging.kt` | `append(programs)` renamed to `append(programmes)`, matching the domain spelling used by `EpgImporter`; KDoc kept | Internal only; call sites are positional |
| `app/.../feature/live/LiveTvViewModel.kt` | `streamToResume` KDoc now explains it is a compatibility alias sharing `channelToResume`'s once-per-ViewModel gate, instead of a second resume implementation | No change; `LiveTvViewModelResumeTest` still pins the single gate |
| `app/.../feature/live/LiveTvScreen.kt` | Resume comment now names the single path | No change |
| `core/.../data/local/dao/CatalogDao.kt` | `pagingSource` and `pagingSourceFavourites` KDoc documents the M6 one-rank ORDER BY (measured height first, name-token fallback, `qualitySort = false` short-circuit) and that the two queries must stay in step | No SQL change |

No public function signature, Room entity/schema/migration, backup JSON field,
playlist/EPG format, or security/auth contract changed. No feature was added.

## 3. Verification

### Targeted tests for the touched M4–M6 behaviour

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*SyncWorkersTest*' \
  --tests '*EpgImporterTest*' \
  --tests '*EpgStagingTest*' --offline

./gradlew :app:testDebugUnitTest --tests '*LiveTvViewModelResumeTest*' --offline
```

Result: **BUILD SUCCESSFUL in 19s** and **BUILD SUCCESSFUL in 15s**.

### Full unit suite (forced rerun)

```bash
./gradlew testDebugUnitTest --offline --rerun-tasks
```

Result: **BUILD SUCCESSFUL in 1m 21s**, 77 actionable tasks, 77 executed.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 17 | 48 | 0 | 0 | 0 |
| `:core` | 97 | 467 | 0 | 0 | 0 |
| **Total** | **114** | **515** | **0** | **0** | **0** |

Same 515-green count as M6; M8 is a refactor/docs milestone and adds no tests
because every touched production behaviour is already pinned by the tests
above (the M4 workers/EPG/staging tests and the M4 live-resume test).

### Benchmarks (forced rerun, fixed fixtures)

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*CoreBenchmarks*' --tests '*RoomBenchmarks*' \
  -i --rerun-tasks --offline
```

Result: **BUILD SUCCESSFUL in 52s**. All `runs=5`, `warmup=2` except the heavy
EPG import (`warmup=1`). Selected medians from this run:

| Benchmark | Median ms |
|-----------|----------:|
| m3u 15k channels | 47.01 |
| xmltv 40k programmes | 64.75 |
| xmltv parseXmltvTime 100k | 11.97 |
| quality estimate 20k names | 9.97 |
| enigma2 15k services | 50.42 |
| catalog paging quality 20k | 237.13 |
| catalog paging first page 20k | 51.03 |
| catalog streamsOfPlaylist 20k | 193.76 |
| zapping neighbours DAO 20k | 18.85 |
| epg import 20k append+swap | 614.47 |

These are a health check, not a result: M8 touches no hot path, and the deltas
against the M6 table are run-to-run noise on this machine (M6 already recorded
up to ~20 % spread on untouched paths). No speedup is claimed.

## 4. LOC delta

Command: `find app/src core/src -name '*.kt' | xargs wc -l`

| Surface | Before M8 (M7 commit) | After M8 | Delta |
|---------|----------------------:|---------:|------:|
| `app/src/main` | 15,836 | 15,840 | +4 |
| `core/src/main` | 16,208 | 16,229 | +21 |
| **Main total** | **32,044** | **32,069** | **+25** |
| `app/src/test` | 1,428 | 1,428 | 0 |
| `core/src/test` | 7,929 | 7,929 | 0 |
| **Test total** | **9,357** | **9,357** | **0** |
| **Grand total** | **41,401** | **41,426** | **+25** |

All +25 lines are comments/KDoc for changed behaviour and corrected README text;
no production logic line was added.

## 5. Not done / not verified

- No device or Compose UI run in this milestone; only JVM unit tests and
  benchmarks were measured.
- The M7 architecture rethink remains a proposal awaiting operator approval; no
  part of it was implemented.
- The benchmark medians above are not a before/after optimization result for M8
  and must not be cited as one.
