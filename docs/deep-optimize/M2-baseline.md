# Deep Optimize — Milestone 2: Baseline

**Task**: T2 (deep-optimize Milestone 2 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `e1f6f1d` (Milestone 1 map)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M1-map.md`

## 1. Goal

Record the measured starting point before any optimization: green (or red)
test state, LOC counts, and reproducible benchmark numbers for the hot paths,
so every later gain is proven against the same environment and fixtures.

No production source (`app/src/main`, `core/src/main`) was modified in this
milestone. Changes are confined to the test benchmark harness.

## 2. Environment

| Item | Value |
|------|-------|
| OS | Linux (Fedora), x86_64 |
| JDK | OpenJDK 27.0.1.0.3, Java toolchain target 17 |
| Gradle | wrapper 9.9.4, configuration cache enabled |
| Android compileSdk | 37.2 (`compileSdkMinor = 2`), minSdk 26, targetSdk 37 |
| Robolectric | 4.18.1 (`@Config(sdk = [34])`) |

## 3. Unit test baseline

Exact command (full CI-equivalent unit suite, both modules, forced rerun):

```bash
./gradlew testDebugUnitTest --rerun-tasks
```

Result: **BUILD SUCCESSFUL in 2m 9s**, 77 tasks executed.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 10 | 38 | 0 | 0 | 0 |
| `:core` | 90 | 441 | 0 | 0 | 0 |
| **Total** | **100** | **479** | **0** | **0** | **0** |

Notes:

- Before this milestone the suite was 477 tests (38 app + 439 core, 99
  classes); the 2 new tests are `RoomBenchmarks` (catalog/zapping and EPG).
  `Bench.kt` is a shared helper compiled into the test source set.
- No already-red tests were observed.
- Benchmark classes are ordinary unit tests, so they are included in the
  suite; individual benchmark output is only visible with `-i`.

## 4. LOC baseline (Kotlin only, excluding `build/`)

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
| `core/src/test` | 91 | 6,749 |
| **Test total** | **101** | **7,471** |
| **Grand total** | **315** | **39,368** |

Main production LOC is unchanged from Milestone 1 (31,897 in 214 files). The
test delta is the baseline harness: `+2` files, `+287` lines (`Bench.kt`,
`RoomBenchmarks.kt`, plus the `CoreBenchmarks` variance output).

## 5. Benchmark harness

Shared reporter in
`core/src/test/java/com/iptvplayer/core/bench/Bench.kt`:

- warms the JIT (`warmup = 2`, `warmup = 1` for the heavy EPG import), then
  runs the block **5 times**; each run's result is kept in a static sink so
  the compiler cannot discard the work;
- prints, with `Locale.ROOT`: `median`, `mean`, `variance` (ms², population
  variance of the 5 samples), standard deviation (`sd`), `min`, `max`, `runs`
  and `warmup`;
- supports an optional `prepare` step run outside the timed section.

Fixtures are fixed; changing them invalidates history:

- `CoreBenchmarks` (`core/.../bench/CoreBenchmarks.kt`):
  - M3U: 15,296 channels with `tvg-id/name/logo/group-title`;
  - XMLTV: 40,000 programmes across 200 channels, two-day window;
  - timeshift: 64 ring entries at 512 KiB, memory segment store 100 × 512 KiB,
    segment cutter 32 MiB (one copy vs triple copy);
- `RoomBenchmarks` (`core/.../bench/RoomBenchmarks.kt`, real in-memory Room via
  Robolectric, real SQLite):
  - 20,000 LIVE channels in one playlist, 40 categories, `epgKey` set to one
    of 200 channels, names carrying 4K/FHD/HD/SD markers;
  - 20,000 EPG programmes (200 channels × 100 slots × 30 min).

Exact commands:

```bash
# Both benchmark classes (core)
./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' --tests '*RoomBenchmarks*' -i

# Parser/timeshift only
./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' -i

# Room/catalogue/EPG only
./gradlew :core:testDebugUnitTest --tests '*RoomBenchmarks*' -i
```

## 6. Baseline numbers (2026-12-15, this session)

All runs: warmup ≥ 1, `runs = 5` unless noted. Median in ms; variance in ms².

### Parsing / timeshift (`:core:testDebugUnitTest --tests '*CoreBenchmarks*'`)

| Benchmark | Warmup | Median ms | Mean ms | Variance ms² | SD ms | Min ms | Max ms |
|-----------|-------:|----------:|--------:|-------------:|------:|-------:|-------:|
| m3u 15k channels | 2 | 34.29 | 35.15 | 3.08 | 1.76 | 32.95 | 37.59 |
| xmltv 40k programmes | 2 | 48.73 | 53.76 | 101.58 | 10.08 | 47.64 | 73.83 |
| timeshift ring 64 segments | 2 | 3.64 | 3.77 | 0.04 | 0.19 | 3.62 | 4.12 |
| memory store 100 × 512KB | 2 | 0.14 | 0.15 | 0.01 | 0.08 | 0.07 | 0.26 |
| cut 32MB one copy | 2 | 4.77 | 5.78 | 1.94 | 1.39 | 4.50 | 7.49 |
| cut 32MB triple copy | 2 | 12.36 | 13.28 | 4.66 | 2.16 | 11.82 | 17.57 |

### Room: catalogue, zapping, EPG (`:core:testDebugUnitTest --tests '*RoomBenchmarks*'`)

| Benchmark | Warmup | Median ms | Mean ms | Variance ms² | SD ms | Min ms | Max ms |
|-----------|-------:|----------:|--------:|-------------:|------:|-------:|-------:|
| catalog streamsOfPlaylist 20k | 2 | 176.27 | 176.75 | 45.87 | 6.77 | 167.74 | 187.68 |
| catalog paging first page 20k | 2 | 45.95 | 51.78 | 156.65 | 12.52 | 44.53 | 76.78 |
| catalog paging quality 20k | 2 | 711.95 | 713.84 | 121.06 | 11.00 | 702.38 | 734.57 |
| catalog paging search HD 20k | 2 | 30.81 | 30.89 | 0.09 | 0.31 | 30.64 | 31.49 |
| zapping streamsOfPlaylist+scan 20k | 2 | 170.46 | 169.09 | 14.27 | 3.78 | 163.67 | 173.62 |
| zapping findByNumber scan 20k (in-memory) | 2 | 1.85 | 2.31 | 0.62 | 0.79 | 1.72 | 3.83 |
| zapping next indexOfFirst 20k (in-memory) | 2 | 1.08 | 1.05 | 0.00 | 0.06 | 0.94 | 1.11 |
| zapping neighbours DAO 20k | 2 | 17.57 | 21.95 | 54.00 | 7.35 | 16.35 | 36.05 |
| catalog import 20k streams | 2 | 1078.08 | 1093.94 | 846.49 | 29.09 | 1069.78 | 1149.82 |
| epg observeNowPlaying 20k | 2 | 1.85 | 2.08 | 0.12 | 0.35 | 1.82 | 2.74 |
| epg upcoming nowNext 20k | 2 | 0.54 | 0.57 | 0.01 | 0.08 | 0.50 | 0.72 |
| epg currentProgram 20k | 2 | 0.47 | 0.54 | 0.02 | 0.14 | 0.39 | 0.74 |
| epg import 20k append+swap | 1 | 584.34 | 588.36 | 695.38 | 26.37 | 552.92 | 634.79 |

Benchmark-method wall time in the test XML: `CoreBenchmarks` 1.6 s,
`RoomBenchmarks` 26.9 s (catalogue seed ~22 s dominates; seeding is outside
timed blocks).

## 7. What the baseline already tells us

- **Zapping loads the whole playlist every switch**: `streamsOfPlaylist 20k`
  (176 ms) + `streamsOfPlaylist+scan` (170 ms) runs on every `switchTo`, while
  the indexed `neighbours DAO` pair is 17.6 ms and in-memory selection is ~1–2
  ms once the list exists.
- **Quality paging is the worst query**: `pagingSource(qualitySort = true)`
  takes 712 ms versus 46 ms for the default order, matching the huge nested
  `REPLACE/UPPER/LIKE` ORDER BY expressions in `CatalogDao`.
- **Catalogue import is SQLite-insert bound**: 20k streams take ~1.08 s for the
  `insertStreams` write alone, before parse/category/plan work.
- **EPG swap is ~0.58 s for 20k programmes** (clear + 20 staging appends +
  swap + count); individual read queries are sub-3 ms at this fixture size, but
  `observeNowPlaying` selects full rows and is re-run on every invalidation.
- **Parser baselines**: M3U 15,296 channels ~34 ms, XMLTV 40,000 programmes
  ~49 ms. Both fit in the same order as the DB work and are easy to watch for
  regressions.

These are the reference numbers for Milestones 4–6; every claimed improvement
will be re-measured with the exact commands above on this machine.
