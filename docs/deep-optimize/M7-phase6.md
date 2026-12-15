# Deep Optimize — M7 Phase 6: EPG generation pointer, staging index and stable provider order

**Task**: T10 (deep-optimize M7 phase 6 follow-up — fix the measured EPG import regression)
**Date**: 2026-12-15
**Feature commit**: `4f43023` (M7 phase 6)
**Parent baseline**: `8e3524e` (M7 phase 3)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**References**: `docs/deep-optimize/M7-rethink.md` (§4.3, §5), graph findings F19/X8

## 1. What phase 6 changed

The guide moved from an explicit `epg_staging` table copied into the live table
at swap time to generation rows in `epg_programs`:

- `epg_programs` gained `generation`; both guide indexes were widened with it.
- `epg_active_generation(playlistId, generation)` points at the live guide.
- Every `EpgDao` read filters on the active generation pointer.
- `EpgStaging.append` now writes parsed rows straight into the new, inactive
  generation in `epg_programs` with a per-row compiled `INSERT OR REPLACE`.
- `epg_staging` gained a `playlistId` index, and `streams.providerOrder` was
  added for stable provider order (schema v29, `MIGRATION_28_29`).

Reads improved measurably (`activate 20k channel-scoped` 112.49 → 81.06 ms,
`currentProgram 20k` 3.03 → 2.01 ms in T9), but the import path regressed.

## 2. Regression diagnosis

T9 measured on this machine (same environment, warmup + 5 runs) in `4f43023`
versus parent `8e3524e`:

| Benchmark | Before (`8e3524e`) | After (`4f43023`) | Delta |
|-----------|-------------------:|------------------:|------:|
| `epg import 20k append+swap` | 670.46 ms median | 835.60 ms median | **+24.6%** |
| `epg sync 20k xmltv HTTP` | 536.92 ms median | 672.46 ms median | **+24.4%** |

T10 reproduced the regression at HEAD `4f43023` in this session:

```bash
./gradlew :core:testDebugUnitTest --offline \
  --tests 'com.iptvplayer.core.bench.RoomBenchmarks.epg benchmarks on 20k programmes' \
  -i --rerun-tasks
```

`BENCH epg import 20k append+swap median=806.69 ms mean=847.79 var=3907.14
ms^2 sd=62.51 min=787.68 max=938.08 runs=5 warmup=1`

A temporary stage profiler on the same 20k fixture split the benchmark:

| Stage | Measured time |
|-------|--------------:|
| `clear` | 1–10 ms |
| `append` (20 × 1000 rows) | **653–795 ms** |
| `swap` | 20–95 ms (20–30 ms after warmup) |

The cost was almost entirely in `append`. Phase 3 wrote its 20k rows into
`epg_staging`, which had no secondary index, using a plain per-row insert, and
copied the staged rows into `epg_programs` with one `INSERT ... SELECT` at swap
time. Phase 6 instead executes 20,000 separate `SQLiteStatement` bind +
`executeInsert` calls directly against the fully indexed live table:

- three secondary indexes are maintained for every row (the widened 4-column
  unique index, the `(playlistId, generation, startUtc, endUtc)` index and the
  global `endUtc` index);
- `INSERT OR REPLACE` performs conflict resolution on every one of those rows;
- roughly 12 binding calls cross the SQLite bridge for every row.

The profiler measured the same 20k rows as ~700 ms of per-row
`INSERT OR REPLACE` versus ~60 ms for a bulk `INSERT ... SELECT` from staging,
confirming that per-row statement/binding overhead on the indexed table — not
the pointer read queries or swap logic — is the cause.

## 3. Fix

`EpgStaging.append` keeps the phase 6 generation ownership and write target
(`epg_programs`, inactive generation) but writes each 100-row chunk with one
multi-row `INSERT OR REPLACE ... VALUES (...), (...)` statement:

- Text columns (`xmltvChannelId`, `title`, `subtitle`, `description`,
  `category`, `rating`, `episodeNumber`, `iconUrl`) remain parameter-bound with
  `?`; null text columns are emitted as SQL `NULL`.
- Internal integer/boolean columns (`playlistId`, `generation`, `startUtc`,
  `endUtc`, `isNew`) are inlined as SQL numeric literals.
- Chunk size is 100 rows, so the statement uses at most 800 bound parameters
  (8 text columns × 100), below SQLite's 999-variable limit on `minSdk = 26`.
- Transaction boundaries, per-playlist grouping, `INSERT OR REPLACE` last-wins
  duplicate handling and `mark`/`discardAfter` id watermarks are unchanged.

No schema, index, DAO query, activation pointer or read path was changed.

## 4. Measured results

Same environment, fixed 20k fixtures, `runs = 5`, `warmup = 1` for import
benchmarks, forcing a rebuild with `--rerun-tasks --offline`. Before numbers
for the fix were taken in a clean detached worktree at `8e3524e` (with the
workspace `local.properties` copied in); after numbers were taken in the
workspace at `4f43023` plus this fix.

Commands:

```bash
# Baseline (clean worktree @ 8e3524e)
./gradlew :core:testDebugUnitTest --offline \
  --tests 'com.iptvplayer.core.bench.RoomBenchmarks.epg benchmarks on 20k programmes' \
  --tests 'com.iptvplayer.core.bench.EpgImportBenchmarks.epg sync 20k xmltv end to end benchmark' \
  -i --rerun-tasks

# Fixed (workspace @ 4f43023 + fix)
./gradlew :core:testDebugUnitTest --offline \
  --tests 'com.iptvplayer.core.bench.RoomBenchmarks.epg benchmarks on 20k programmes' \
  --tests 'com.iptvplayer.core.bench.EpgImportBenchmarks.epg sync 20k xmltv end to end benchmark' \
  -i --rerun-tasks
```

| Benchmark | Before (`8e3524e`) median (var, sd, min–max) | Regressed (`4f43023`, T9) | Fixed median (var, sd, min–max) | Delta vs before |
|-----------|----------------------------------------------|---------------------------|---------------------------------|----------------:|
| `epg import 20k append+swap` | 614.52 ms (438.79 ms², 20.95, 587.11–640.29) | 835.60 ms | **487.76 ms** (811.48 ms², 28.49, 457.61–539.59) | **-20.6%** |
| `epg sync 20k xmltv HTTP` | 687.68 ms (4522.36 ms², 67.25, 629.05–819.26) | 672.46 ms | **410.48 ms** (1386.01 ms², 37.23, 404.20–502.96) | **-40.3%** |

T9's earlier baseline medians for the same two rows were 670.46 ms and
536.92 ms; the fixed medians are below both prior baseline measurements, and
below the regressed `4f43023` medians by 41.6% and 39.0% respectively.

Read-path rows in the same fixed run (unchanged code path; used only as
controls): `observeNowPlaying 20k` 8.66 ms, `upcoming nowNext 20k` 1.25 ms,
`currentProgram 20k` 1.52 ms.

## 5. Verification

Targeted EPG suite (staging, generations, importer, v28→v29 migration and
migration coverage) — includes `duplicate programme keys do not roll back the
swap`, which asserts the last-wins `INSERT OR REPLACE` result:

```bash
./gradlew :core:testDebugUnitTest --offline \
  --tests 'com.iptvplayer.core.data.local.EpgStagingTest' \
  --tests 'com.iptvplayer.core.data.local.EpgGenerationTest' \
  --tests 'com.iptvplayer.core.data.importer.EpgImporterTest' \
  --tests 'com.iptvplayer.core.data.local.Phase6MigrationTest' \
  --tests 'com.iptvplayer.core.data.local.EpgStagingMigrationTest' \
  --rerun-tasks
```

Result: **BUILD SUCCESSFUL in 1m 32s**, 38 tasks executed.

Adversarial checks:

- Reachability: `EpgImporter.sync` calls `EpgStaging.append` per parsed batch on
  normal syncs and 304 merges; the benchmark exercises the same method.
- Preconditions: no new setup; chunk size is fixed and bounded by the 800
  parameter ceiling on `minSdk = 26`.
- Downstream: duplicate-key importer test and migration tests stay green.
- Scope: only `EpgStaging.kt` and this doc changed; schema v29, DAO queries and
  read paths are identical to `4f43023`.
- Alternative explanations: the stage profiler isolated the regression to
  `append` (~700 ms of ~780 ms), and direct strategy measurements showed
  multi-row batching at ~330–390 ms while staging bulk-copy alone was ~60 ms,
  matching the observed after medians.
