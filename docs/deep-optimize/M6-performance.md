# Deep Optimize — Milestone 6: Performance

**Task**: T7 (deep-optimize Milestone 6 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `1b74908` (Milestone 5 — simplify)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M1-map.md`, `M2-baseline.md`

## 1. Goal

Cut measured hot-path cost without changing public API contracts, database
schema/migrations/indexes, persisted formats, or security/auth behavior. Every
improvement below is compared against a baseline measured earlier in this same
session with the same fixed fixtures, JVM, warmup and 5 runs.

No schema/index/migration or public method signature was changed. No feature
was added.

## 2. Measured results (same environment, fixture and command)

Command (both modules forced to rerun; fixed fixtures in `CoreBenchmarks` and
`RoomBenchmarks`):

```bash
./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' --tests '*RoomBenchmarks*' -i --rerun-tasks --offline
```

All rows: `runs = 5`, `warmup = 2` (`epg import = 1`), median ± population
variance reported by `Bench.measure`.

### Improved paths

| Benchmark | Before median (variance) | After median (variance) | Delta |
|-----------|--------------------------|-------------------------|-------|
| catalog paging quality 20k | 683.44 ms (170.59 ms²) | 222.94 ms (4.48 ms²) | **3.07× faster (-67.4%)** |
| quality estimate 20k names | 53.08 ms (195.36 ms²) | 3.11 ms (108.24 ms²) | **17.1× faster (-94.1%)** |
| xmltv parseXmltvTime 100k | 12.21 ms (0.21 ms²) | 11.02 ms (0.03 ms²) | **-9.7%** |
| xmltv 40k programmes | 60.04 ms (154.84 ms²) | 49.45 ms (103.64 ms²) | **-17.6%** |
| enigma2 15k services (isolated runs) | 27.33 ms (25.66 ms²) | 20.58 ms (17.29 ms²) | **-24.7%** |

Enigma2 is noisy inside the full benchmark class (before 23.64 ms, final full
run 22.88 ms, both with wide spread). The table uses isolated runs of the
`CoreBenchmarks.enigma2` test only; each side was run three times in fresh
Gradle processes with the usual 2 warmups + 5 measured runs, and the medians
of those runs were: old 27.33 / 26.90 / 30.50 ms, new 20.58 / 20.36 / 21.38 ms.

### Regression controls (unchanged paths / side-by-side queries)

| Benchmark | Before median | After median | Note |
|-----------|--------------:|-------------:|------|
| catalog paging first page 20k | 47.45 ms | 44.67 ms | No default-order regression; the rewritten ORDER BY keeps the `qualitySort = 0` fast path |
| catalog paging search HD 20k | 30.83 ms | 31.97 ms | Within run noise |
| m3u 15k channels | 37.60 ms | 40.28 ms | Parser left untouched (see §4) |
| zapping streamsOfPlaylist+scan 20k | 172.02 ms | 212.59 ms | Untouched control; shows machine/JIT noise on this run |
| zapping findByNumber scan 20k (in-memory) | 2.28 ms | 3.56 ms | Cached-list selection path |
| zapping next indexOfFirst 20k (in-memory) | 1.18 ms | 1.50 ms | Cached-list next/previous path |
| zapping neighbours DAO 20k | 16.89 ms | 20.44 ms | Untouched control |
| catalog import 20k streams | 1081.13 ms | 1110.82 ms | SQLite/Room insert bound; not optimized |
| epg import 20k append+swap | 571.27 ms | 566.30 ms | Statement leak fixed only; no claim |
| epg observeNowPlaying 20k | 2.48 ms | 2.80 ms | Untouched control |

## 3. Changes and evidence

### 3.1 Catalog quality paging query (`CatalogDao.pagingSource` / `pagingSourceFavourites`)

- Replaced 14 repetitions of the six-deep `REPLACE(REPLACE(...UPPER(s.name)...))`
  expression with one boundary-aware `GLOB` per token group on
  `(' ' || UPPER(s.name) || ' ')`, and merged the two ORDER BY tier/quality
  `CASE`s into one rank expression (`-4..-1` measured, `6..9` name-ranked,
  `20` unmarked; `qualitySort = 0` still short-circuits to `0`).
- Matches the same token rules: punctuation `| - ( ) . /` or space on both
  sides; `FHD1080` and `[4K]` still do not count.
- Pinned by new `CatalogPagingOrderTest` (3 tests: default order, quality order
  with measured stats and punctuation names, favourites subset order).
- Verified the old normalized `LIKE` and new `GLOB` predicates agree over 5,000
  randomized punctuation/token name samples.
- No schema/index added; the query still returns `PagingSource<Int, Stream>`.

### 3.2 Zapping and player hot path (`PlayerViewModel`, `PlayerScreen`)

- `PlayerViewModel` now caches the playlist channel list per `(playlistId, kind)`
  for the lifetime of the player screen. `switchTo`, `promoteFloating` and
  `findByNumber` reuse it instead of calling `catalog.channelsOf` (a full
  20k-row read, measured at 172–212 ms in RoomBenchmarks) on every switch.
- When no category is selected, the cached list is used directly rather than
  allocating a filtered copy; a selected category still filters as before.
- `PlayerScreen` no longer maps the full channel list to `PickerEntry` values
  while the picker overlay is closed; `canZap`/`canPick` are derived from list
  sizes, and picker entries are remembered only inside the open-overlay branch.
- `LiveTvScreen` no longer calls `nowPlayingIn(nowPlaying)` twice per row.
- Pinned by new `PlayerViewModelZappingTest` (next/previous order and wrap on
  the cached list).
- Basis for the per-zap saving: `zapping streamsOfPlaylist+scan 20k`
  (172 ms baseline) vs in-memory `findByNumber`/`indexOfFirst` (1–2 ms) in the
  same harness. The full app-level before/after was not separately benchmarked;
  the VM behaviour test is the correctness gate.

### 3.3 Parser allocation hotspots

- **XmltvParser.parseXmltvTime**: replaced `ZoneOffset`/`LocalDateTime`
  allocation, exception-driven validation and `runCatching` with direct digit
  parsing, explicit calendar validation (`daysInMonth`), `daysFromCivil` and
  integer offset math. Invalid dates/offsets still return `0L`.
  - New equivalence test compares the result with a `java.time` reference over
    years 0–9999, leap/invalid months and days, and ten zone/edge strings.
  - Bench: `xmltv parseXmltvTime 100k` 12.21 → 11.02 ms; full 40k parse
    60.04 → 49.45 ms.
- **Enigma2Parser.percentDecode**: keeps a growable `ByteArray` and writes
  UTF-8 bytes directly (hex escapes decoded to bytes, surrogate pairs handled)
  instead of allocating `String` + `ByteArray` per character; one final
  `String(...)` decode.
  - Existing UTF-8 escape test remains green; isolated bench 27.33 → 20.58 ms.
- **EpgStaging.append**: closes the compiled `SQLiteStatement` in a `finally`
  (it was leaked once per batch). No performance gain claimed.

### 3.4 Compose hot-path allocations

- `ChannelQuality.estimate`: replaced `name.uppercase().split(Regex(...))`
  (regex + list + token strings per call) with an allocation-light token scan
  over the uppercased string. Existing `ChannelQualityEstimateTest` plus new
  benchmark row (`quality estimate 20k names` 53.08 → 3.11 ms).
- `PosterCard` / `HeroBanner`: remember the Coil `ImageRequest` keyed by
  `(context, safeUrl)` instead of rebuilding it on every recomposition.
- These Compose-only request/mapping changes are covered by compilation and
  the existing suite; they have no standalone JVM benchmark claim beyond the
  `ChannelQuality` row above.

### 3.5 Tried and reverted

- `M3uParser.parseExtInf` specialized attribute parser (avoiding the
  `HashMap`/lowercased keys): measured `m3u 15k channels` 37.60 → 36.52 ms
  (≈3%, inside the 25–157 ms² run variance) while adding ~100 lines. Per the
  decision gate (`<5%` gain with added complexity) it was reverted; the M3U
  parser remains unchanged.

## 4. Tests

Full CI-equivalent suite after the milestone:

```bash
./gradlew testDebugUnitTest --offline --rerun-tasks
```

Result: **BUILD SUCCESSFUL in 1m 18s**, 77 tasks executed.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 17 | 48 | 0 | 0 | 0 |
| `:core` | 97 | 467 | 0 | 0 | 0 |
| **Total** | **114** | **515** | **0** | **0** | **0** |

This milestone added 7 core test cases (3 in `CatalogPagingOrderTest`, 1
timestamp equivalence test in `XmltvParserTest`, 3 benchmark rows in
`CoreBenchmarks`) and 1 app test (`PlayerViewModelZappingTest`), +8 total from
the 507-green M5 state.

## 5. LOC delta

Command: `find app/src core/src -name '*.kt' | xargs wc -l`

| Surface | Before M6 (M5 commit) | After M6 | Delta |
|---------|----------------------:|---------:|------:|
| `app/src/main` | 15,808 | 15,836 | +28 |
| `core/src/main` | 16,098 | 16,208 | +110 |
| **Main total** | **31,906** | **32,044** | **+138** |
| `app/src/test` | 1,330 | 1,428 | +98 |
| `core/src/test` | 7,648 | 7,929 | +281 |
| **Test total** | **8,978** | **9,357** | **+379** |
| **Grand total** | **40,884** | **41,401** | **+517** |

Main growth is explicit parser math/UTF-8 handling and documentation comments;
test growth is the new pinned tests and benchmark rows.

## 6. Not done / not verified

- Catalog import (20k `insertStreams`) and EPG append+swap were measured and
  left untouched: they are SQLite/Room insert bound and schema/index changes
  are forbidden by the task constraints.
- `observeNowPlaying` still selects full rows; changing the returned type or
  adding an index would be a public/schema change, so it was not modified.
- Compose picker laziness/request remembering were not measured on a device or
  Compose benchmark harness (no macrobenchmark target in repo).
- Benchmark noise is visible on untouched paths (up to ~20% on this machine);
  conclusions are based on the multi-fold wins and repeated isolated runs, not
  on single noisy deltas.
