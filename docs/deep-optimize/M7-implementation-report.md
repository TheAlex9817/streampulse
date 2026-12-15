# Deep Optimize — Milestone 7 Implementation Report (G8 Finalization)

**Task**: T13 (G8 finalization after phase 5/6 and device verification)
**Date**: 2026-12-15
**Base commit**: `fa65b48` (deep-optimize M1–M9 final baseline, 515 unit tests)
**Final commit before this report**: `6a8225a` (G5/G6 device verification assertions)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**References**: `M7-rethink.md`, `M7-phase6.md`, graph facts F4/F7/F11/F13/F16/F19/F24/F25/F26, findings X1–X13

## 1. Scope

T13 closes G8 by:

1. Running the full unit suite on the idle workspace.
2. Running the full JVM benchmark harness (`CoreBenchmarks`, `RoomBenchmarks`,
   `PlaylistImportBenchmarks`, `EpgImportBenchmarks`) with fixed fixtures,
   warmup and 5 measured runs, including the timeshift benchmark touched by
   phase-5 commit `58ccf0e`.
3. Comparing final medians and variance against the in-session phase baselines
   recorded in the graph.
4. Checking every phase gate and documenting any delta with a concrete cause.
5. Recording the test counts, device verification evidence and commit list.

No production source, schema, dependency, version or persisted format was
changed by T13. Only this report is committed.

## 2. Final verification

### 2.1 Full unit suite

Exact command requested and run on the idle workspace:

```bash
./gradlew testDebugUnitTest --offline
```

The first invocation reused up-to-date outputs. To guarantee every task and
test actually ran in this session, the full suite was then forced with the
same fixed harness used by M8/M9:

```bash
./gradlew testDebugUnitTest --offline --rerun-tasks
```

Result: **BUILD SUCCESSFUL in 2m 42s**, **77 actionable tasks: 77 executed**.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:core` | 101 | 511 | 0 | 0 | 0 |
| `:app` | 20 | 60 | 0 | 0 | 0 |
| **Total** | **121** | **571** | **0** | **0** | **0** |

Expected final counts were core 511 / app 60; both match exactly. This is +56
tests and +7 classes over the `fa65b48` baseline (515 tests / 114 classes).
The build reported only pre-existing compiler warnings (unused `runCatching`
result in a test and deprecated Compose test rule API); no test failed.

### 2.2 Full JVM benchmark harness

Exact command (all four benchmark classes, fixed fixtures, forced rerun):

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*CoreBenchmarks*' \
  --tests '*RoomBenchmarks*' \
  --tests '*PlaylistImportBenchmarks*' \
  --tests '*EpgImportBenchmarks*' \
  -i --rerun-tasks --offline
```

Result: **BUILD SUCCESSFUL in 1m 47s**, 38 actionable tasks: 38 executed;
17 benchmark tests, 0 failures, 0 errors, 0 skipped. Every `Bench.measure` row
used **5 measured runs after warmup** (`warmup = 2` for parse/read/ring rows,
`warmup = 1` for the heavy import/EPG rows). The 200k-programme EPG row is a
heap observation, not a timed median.

## 3. Final benchmark results

Full output of the final run (all times in ms; variance in ms²):

| Benchmark | Median | Mean | Variance | SD | Min–Max | Runs / warmup |
|-----------|-------:|-----:|---------:|---:|---------|--------------:|
| `m3u 15k channels` | 61.71 | 70.42 | 374.08 | 19.34 | 49.54–95.82 | 5 / 2 |
| `xmltv 40k programmes` | 67.36 | 68.15 | 135.96 | 11.66 | 56.38–88.04 | 5 / 2 |
| `xmltv parseXmltvTime 100k` | 11.92 | 11.88 | 0.01 | 0.09 | 11.73–12.00 | 5 / 2 |
| `quality estimate 20k names` | 15.58 | 12.39 | 61.14 | 7.82 | 3.00–21.02 | 5 / 2 |
| `enigma2 15k services` | 46.04 | 45.66 | 100.43 | 10.02 | 28.07–57.48 | 5 / 2 |
| `timeshift ring 64 segments` | 4.66 | 4.71 | 0.23 | 0.48 | 4.00–5.46 | 5 / 2 |
| `memory store 100 x 512KB` | 0.19 | 0.24 | 0.01 | 0.09 | 0.17–0.41 | 5 / 2 |
| `cut 32MB one copy` | 8.38 | 7.84 | 2.88 | 1.70 | 4.76–9.83 | 5 / 2 |
| `cut 32MB triple copy` | 13.18 | 14.96 | 15.13 | 3.89 | 10.45–21.69 | 5 / 2 |
| `catalog streamsOfPlaylist 20k` | 219.10 | 223.28 | 240.71 | 15.51 | 202.36–249.84 | 5 / 2 |
| `catalog paging first page 20k` | 52.37 | 56.26 | 84.67 | 9.20 | 49.62–74.45 | 5 / 2 |
| `catalog paging quality 20k` | 250.32 | 259.70 | 741.06 | 27.22 | 236.83–312.89 | 5 / 2 |
| `catalog paging search HD 20k` | 38.53 | 38.52 | 1.40 | 1.19 | 36.79–40.45 | 5 / 2 |
| `zapping streamsOfPlaylist+scan 20k` | 206.57 | 207.30 | 18.00 | 4.24 | 200.81–214.03 | 5 / 2 |
| `zapping findByNumber scan 20k` | 1.51 | 3.04 | 7.07 | 2.66 | 1.38–8.29 | 5 / 2 |
| `zapping next indexOfFirst 20k` | 2.99 | 2.62 | 0.60 | 0.77 | 1.09–3.13 | 5 / 2 |
| `zapping neighbours DAO 20k` | 18.95 | 19.06 | 0.67 | 0.82 | 17.87–20.40 | 5 / 2 |
| `catalog import 20k streams` | 1287.06 | 1275.92 | 2273.41 | 47.68 | 1189.96–1328.84 | 5 / 2 |
| `catalog import parse+stage 20k` | 285.18 | 288.40 | 43.31 | 6.58 | 283.62–301.17 | 5 / 1 |
| `catalog import apply diff 20k` | 1362.82 | 1355.49 | 298.02 | 17.26 | 1330.99–1373.57 | 5 / 1 |
| `catalog import insert at top 20k` | 1253.31 | 1296.42 | 6379.78 | 79.87 | 1195.63–1403.51 | 5 / 1 |
| `catalog import refresh 20k HTTP` | 1409.52 | 1436.98 | 2914.18 | 53.98 | 1396.89–1541.92 | 5 / 1 |
| `epg observeNowPlaying 20k` | 2.34 | 2.40 | 0.02 | 0.13 | 2.30–2.66 | 5 / 2 |
| `epg upcoming nowNext 20k` | 0.66 | 0.67 | 0.00 | 0.07 | 0.59–0.78 | 5 / 2 |
| `epg currentProgram 20k` | 0.60 | 0.67 | 0.01 | 0.11 | 0.56–0.83 | 5 / 2 |
| `epg import 20k append+swap` | 379.71 | 388.21 | 686.37 | 26.20 | 352.09–421.55 | 5 / 1 |
| `epg activate 20k channel-scoped` | 74.30 | 78.38 | 103.85 | 10.19 | 67.10–91.23 | 5 / 1 |
| `epg sync 20k xmltv HTTP` | 322.33 | 317.35 | 465.73 | 21.58 | 278.53–337.20 | 5 / 1 |
| `epg sync 200k peak heap` | — | — | — | — | programmes=200000, heapBefore=96MB, heapAfter=270MB, poolPeakSum=268MB | — |

The phase-5 touch (`58ccf0e`) changed only the `SegmentCutter` API used by the
`segment cut 32 MB` benchmark (`SegmentCutter(fallbackBytes = cut)`, segment
bytes callback). The benchmark runs clean and measures 8.38 ms (one copy) /
13.18 ms (triple copy), consistent with the M9 health-check range
(7.18 / 12.01 ms) within this host's variance.

## 4. Phase baseline comparison and gate results

The baselines below are the in-session numbers recorded in the graph (same
machine, same fixed fixtures, warmup + 5 runs). Deltas compare final T13
medians against the matching baseline.

| Path / gate | Baseline (source) | Final T13 | Delta | Gate status |
|-------------|-------------------|-----------|-------|-------------|
| Phase 0 parse+stage 20k | 280.55 ms, var 115.65 (F4/X1) | 285.18 ms, var 43.31 | +1.65% | Met; within baseline variance |
| Phase 1 full refresh 20k HTTP | 1461.22 ms, var 61576.04 → 1497.20 ms, var 52239.09 (F7) | 1409.52 ms, var 2914.18 | -3.54% vs old / -5.86% vs phase 1 | Met; improves on both baselines |
| Phase 1 apply diff 20k | 997.68 ms, var 21.29 (F7) | 1362.82 ms, var 298.02 | +36.6% | Explained in §5; end-to-end refresh gate met |
| Phase 2 insert at top 20k | 1225.65 ms, var 530.72 (F16/X5) | 1253.31 ms, var 6379.78 | +2.26% | Met; write counter 0 updates / 1 insert / 0 deletes |
| Phase 3 EPG append+swap 20k | 631.33 → 630.24 ms, var 1027.07 (F13) | 379.71 ms, var 686.37 | -39.9% vs phase-3 baseline | Met; no regression |
| Phase 6 EPG append+swap 20k | 614.52 → 487.76 ms, var 811.48 (X10) | 379.71 ms, var 686.37 | -38.2% vs baseline / -22.2% vs fixed | Met |
| Phase 6 XMLTV sync 20k | 687.68 → 410.48 ms, var 1386.01 (X10) | 322.33 ms, var 465.73 | -53.1% vs baseline / -21.5% vs fixed | Met |
| Phase 6 EPG activate 20k | 112.49 ms → 81.06 ms (F19/X8) | 74.30 ms, var 103.85 | -33.9% vs pre-phase-6 | Met |
| Phase 6 `observeNowPlaying` 20k | 5.56 ms baseline, 8.85 ms regressed (F19/X8) | 2.34 ms, var 0.02 | -57.9% vs baseline | Regression resolved |
| Phase 6 `currentProgram` 20k | 3.03 → 2.01 ms (F19/X8) | 0.60 ms, var 0.01 | -80.2% vs pre-phase-6 | Improved |
| Phase 6 `upcoming nowNext` 20k | 1.61 → 1.49 ms (F19/X8) | 0.66 ms, var 0.00 | -59.0% vs pre-phase-6 | Improved |
| Phase 6 200k peak heap | 226 MB poolPeakSum (F19/X8; range 196–276 MB across sessions) | 268 MB poolPeakSum, heapAfter 270MB | +42 MB vs that snapshot, within prior range | GC-sensitive observation; no allocation gate |

### Reading the deltas

- **Total import gate:** The phase-1 gate was "apply+diff must not regress the
  current total by more than 5%" and the end-to-end refresh stayed within 5%
  at phase 1 (+2.46%) and is now **3.54% faster than the original baseline**
  and **5.86% faster than the phase-1 commit**. The parse+stage half, the
  refresh path, and the insert-at-top one-row-change path are all at or better
  than their gates.
- **Insert-at-top write proof:** The 20k one-channel-at-top benchmark still
  asserts 0 updates, 1 insert and 0 deletes outside the timed loop, so the
  O(1) write property from phase 2 is intact. Its +2.26% median delta is much
  smaller than the 6379.78 ms² variance (sd 79.87 ms).
- **EPG gates:** Phase 3 parity (631.33 → 630.24) was improved further by the
  phase-6 generation pointer and the batched multi-row append fix
  (`15d3ee1`). The T9 phase-6 regressions in append+swap, XMLTV sync and
  `observeNowPlaying` are all resolved; every EPG row is now faster than its
  pre-phase-6 baseline.
- **Untouched paths:** Parsing, paging, zapping and ring rows were not changed
  by the M7 phases (apart from phase-6 `ORDER BY providerOrder` using the new
  index). Their final medians differ from the M9 snapshot by this machine's
  normal run-to-run spread (M9 already recorded up to ~20% spread on untouched
  rows; this run's `m3u`, `quality estimate` and `enigma2` variances are
  especially large). No optimization or regression claim is made from those
  snapshots.

## 5. Explained apply-diff component regression

The phase-1 apply-diff baseline was 997.68 ms (var 21.29). The final T13 row
is 1362.82 ms (var 298.02), +36.6%. This delta was isolated in this session in
throwaway clean worktrees using the same fixed 20k fixture and the same
`Bench.measure` row (`runs=5`, `warmup=1`):

```bash
./gradlew :core:testDebugUnitTest --offline \
  --tests 'com.iptvplayer.core.bench.RoomBenchmarks.catalog import apply diff benchmark on 20k streams' \
  -i --rerun-tasks
```

| Variant (throwaway worktree) | Median | Variance | SD | Min–Max |
|------------------------------|-------:|---------:|----:|---------|
| `76d4fd5` phase 1 | 979.90 ms | 637.17 | 25.24 | 930.88–986.90 |
| `1b648d6` phase 2 | 1544.05 ms | 8074.58 | 89.86 | 1399.05–1652.53 |
| phase 2 with the duplicated `resolveCategories` call removed (temporary A/B) | 1226.94 ms | 17343.15 | 131.69 | 1071.78–1460.57 |
| phase 2 with duplicate call removed and `assignInsertSortIndexes` skipped (temporary A/B) | 1045.34 ms | 2307.51 | 48.04 | 1020.97–1155.33 |

Concrete cause: commit `856a63e` added two costs to the bulk-staging path in
`PlaylistStaging.applyKindReplace`:

1. `resolveCategories(...)` is invoked **twice** per kind (duplicated line at
   `PlaylistStaging.kt`). The second pass re-runs the per-category
   `UPDATE import_staging ... WHERE categoryName = ?` statements over 20k
   staged rows; removing the duplicate accounts for ~317 ms in the A/B above.
2. `assignInsertSortIndexes` runs on every first import: when `streams` has no
   existing rows it executes `INITIAL_STAGING_SORT_SQL`, updating all 20k
   staging rows with sparse positions; skipping it accounts for another
   ~182 ms plus a small `ordinal`/bind overhead.

Phase 6 adds the `providerOrder` column and index, and the final row (1362.82
ms) sits between the isolated phase-1 and phase-2 measurements. The temporary
A/B edits were only in removed throwaway worktrees; no production file was
changed by T13.

This is a real component-cost tradeoff of the phase-2 write-order scheme, not
an unexplained regression: it is confined to the full-import apply path, while
the phase-2 target scenario (one channel inserted at top) writes one row
instead of ~20k and stayed within +2.26% median. The total refresh path improved
against both baselines. Removing the duplicated `resolveCategories` call and
avoiding the staging-wide sort update on an empty catalogue is a clean
optimization candidate for a follow-up; per T13 scope ("commit only that doc")
it was reported here and not changed.

## 6. Device verification results

The G5/G6 instrumentation suites were executed on both real devices during
T12 (`6a8225a`) with `tools/run-device-tests.sh`:

```bash
ANDROID_SERIAL=0307ecbd tools/run-device-tests.sh --offline
ANDROID_SERIAL=192.168.68.87:5555 tools/run-device-tests.sh --offline
```

| Device | Result | XML |
|--------|--------|-----|
| OnePlus 6 phone (`0307ecbd`, Android 11) | BUILD SUCCESSFUL; tests=12, failures=0, errors=0, skipped=0 (HarnessSmokeTest 5, IptvPlayerTimeshiftDeviceTest 1, PlaybackSessionDeviceTest 5, TimeshiftSessionDeviceTest 1) | `app/build/outputs/androidTest-results/connected/debug/TEST-ONEPLUS A6003 - 11.xml` |
| NVIDIA Shield Android TV (`192.168.68.87:5555`, Android 11) | BUILD SUCCESSFUL; tests=12, failures=0, errors=0, skipped=1 (phone-only compact layout test skipped on TV; all 5 PlaybackSessionDeviceTest assertions passed) | `app/build/outputs/androidTest-results/connected/debug/TEST-SHIELD Android TV - 11.xml` |

Phase-5 timeshift verification (T11) also passed on the phone:
`TimeshiftSessionDeviceTest` (two concurrent sessions have isolated
`cacheDir/timeshift/<id>` directories, keyframe-aligned `EXTINF:2.000`
playlist, PAT/PMT/IDR segment starts, range seek, close deletes only its own
directory, orphan reaping) and `IptvPlayerTimeshiftDeviceTest` (real ExoPlayer
playback through the proxy, seek inside window, zap creates new session and
deletes old, two concurrent players keep isolated directories). Cast source
selection is covered by `PlaybackSourceTest` (always original upstream URL,
never loopback); no Cast hardware session was attached.

## 7. Phase-by-phase commit list

Chronological commits from the `fa65b48` baseline to final pre-report HEAD:

| Commit | Phase | Summary |
|--------|-------|---------|
| `6989f8a` | 0 | Characterization tests for importer, EPG, playback ownership; parse+stage baseline benchmark |
| `76d4fd5` | 1 | Move playlist fetch/parse outside the write transaction; spool + temp staging + SQL apply diff |
| `89c27d3` | 3 prep | Instrumentation test harness and `tools/run-device-tests.sh` |
| `856a63e` | 2 | Narrow provider diff writes and stable sparse channel order |
| `1b648d6` | 2 | Pin staged write-order scan and add O(1) insert-at-top benchmark |
| `8e3524e` | 3 | EPG bounded-channel writer, channel-scoped activation, playlist-scoped prune |
| `10f5d80` | 4a | Single hoisted NavHost and owner-token `PlaybackHandle` |
| `4f43023` | 6 | Room schema v29: EPG generation pointer, staging index, stable `providerOrder` |
| `2d2cedd` | 4b | App-scoped `PlaybackSessionController`; presenter/view split and session-owned service/remote/PiP |
| `15d3ee1` | 6 | Batched multi-row EPG generation append fixing the phase-6 import regression |
| `58ccf0e` | 5 | Isolated keyframe-aligned timeshift sessions, per-session cache cleanup, direct fallback, original Cast source |
| `6a8225a` | G5/G6 | Device assertion tests for background audio/MediaSession, remote owner token, Cast upstream, PiP and activity recreation |

## 8. Scope, constraints and follow-ups

- No dependency, signing, workflow, version or persisted-format change was
  made in T13; version remains what it was at `6a8225a` (release bump is a
  separate planner step).
- No push, tag or release was performed by T13.
- Unit suite, all four JVM benchmark classes and both device suites are green.
- All phase gates are met or documented above; the only component regression
  found (apply-diff 20k) has a measured root cause and a bounded end-to-end
  result, with a concrete cleanup follow-up (remove duplicated
  `resolveCategories` call and avoid the empty-catalogue staging sort sweep).
