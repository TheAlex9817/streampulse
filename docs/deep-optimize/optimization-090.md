# Playlist import measurements after 0.9.0

The local 20,000-channel HTTP import took **18.4% less time** (1.23× throughput)
from `ea4aca4` to `69fc8f8`. This measures a fixed fixture, not device playback
or a remote provider. Production Kotlin went from 34,444 to 34,429 lines.

## Reproduce

Final debug APK built successfully. All 574 JVM tests passed in 121 suites
(571 before the changes), with no failures, errors or skips.

```sh
./gradlew :app:assembleDebug testDebugUnitTest --offline --rerun-tasks
./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' --tests '*RoomBenchmarks*' --tests '*PlaylistImportBenchmarks*' --tests '*EpgImportBenchmarks*' -i --rerun-tasks --offline
git ls-files '*/src/main/*.kt' | xargs wc -l
```

Same Linux host, JDK 27, Gradle 9.9.4. One warmup and five timed runs per
row. Cells show median ms / variance ms². The middle column includes the
dependency updates, fixes and simplifications through `74ca2bb`.

| Workload | Baseline | One category pass | Sparse positions at insert (final) |
|---|---:|---:|---:|
| HTTP import | 1301.31 / 1596.95 | 1048.76 / 139.88 | 1061.87 / 678.19 |
| Apply to empty catalog | 1139.62 / 115.70 | 957.21 / 121.10 | 914.81 / 150.95 |
| Insert at top | 1096.87 / 57.26 | 904.50 / 61.07 | 884.73 / 57.63 |
| Parse and stage | 276.94 / 127.37 | 260.02 / 31.53 | 260.15 / 153.25 |
| EPG activation | 88.67 / 147.37 | 109.59 / 243.97 | 88.62 / 106.63 |

Most of the gain came from resolving categories once instead of twice.
Binding sparse positions removed a full staging update and simplified the
code. It reduced empty-catalog apply by another 4.4%, but did **not** improve
the HTTP median over the intermediate build. `PlaylistImporterTest` pins
exact positions on first import and when a dense legacy gap is exhausted.

## Changes and limits

- `b6e3584`: Core KTX 1.19.1 → 1.20.0; MediaRouter 1.9.0 → 1.9.1.
  Other catalog groups and the wrapper stayed pinned: no newer numeric
  stable versions found in Google Maven, Central and Gradle metadata.
  No lockfile exists. A repeated comparison did not reproduce the initial
  magnitude of XMLTV, quality and zapping slowdowns. EPG timings varied.
- `f108123`: accepted both DeepSeek fixes after observing failing tests.
  `PlaylistFormatTest` rejects null OTC guide entries and preserves URL order.
  `PlayerViewModelZappingTest` checks volume transfer, muted playback and
  reuse of both local players. Cast was not tested.
- `c2a9555`: reused floating window setup, the player fixture and stream
  naming. Rejected merging prefix readers: read errors behave differently.
- Keep the spool and transactional catalog update. A set-based category
  mapping could reduce scans for many groups, but needs a separate profile
  and evidence that name and remote-ID precedence stay identical. No redesign
  was applied. No device reset, connected tests or live-provider checks ran.
- Follow-up hypotheses, not confirmed bugs: category changes during zapping,
  background service transitions, deep-link replay and provider reorder rules.
  No changes to those policies or to saved formats.
