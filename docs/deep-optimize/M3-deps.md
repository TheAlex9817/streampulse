# Deep Optimize — Milestone 3: Dependencies

**Task**: T3 (deep-optimize Milestone 3 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `b7ca11d` (Milestone 2 baseline)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M2-baseline.md`

## 1. Goal

Inventory every direct dependency and build tool, verify each against the
latest stable release in its upstream registry, and upgrade one package or
group at a time with the full test suite and baseline benchmark green between
groups, never mixing dependency upgrades with optimization.

## 2. Inventory

Sources checked:

- `gradle/libs.versions.toml` — the single version catalog for both modules.
- `app/build.gradle.kts`, `core/build.gradle.kts`, root `build.gradle.kts`.
- `gradle/wrapper/gradle-wrapper.properties`.
- No Gradle lockfile is committed; transitive versions are resolved by Gradle
  from `google()` and `mavenCentral()` on every build.

Direct entries: 30 version refs in `[versions]` (covers all library and plugin
aliases) plus 2 libraries pinned directly in `[libraries]`
(`androidx.mediarouter:mediarouter`, `play-services-cast-framework`), the
Gradle wrapper, and the JDK target (17).

Classification (groups used by the catalog and build files):

- **Build plugins**: AGP 9.5.3, Kotlin 2.5.0, KSP 2.3.15, Hilt 2.61 (plugin).
- **Runtime**: Compose BOM 2026.12.00, Material3 adaptive 1.5.0, core-ktx
  1.19.1, activity-compose 1.13.0, lifecycle 2.11.1, navigation 2.10.2,
  Room 2.8.5, desugar_jdk_libs 2.1.5, Media3 1.11.1, WorkManager 2.12.0,
  DataStore 1.3.0, Paging 3.5.3, kotlinx-coroutines 1.11.0,
  kotlinx-serialization 1.13.0, OkHttp 5.5.1, Coil 3.7.0, ZXing 3.5.4,
  tv-material 1.1.0, tvprovider 1.1.0, mediarouter 1.9.0,
  play-services-cast-framework 23.0.0, Hilt extensions 1.4.0.
- **Test / androidTest**: JUnit 4.13.2, androidx.test.ext:junit 1.3.0,
  Espresso 3.7.0, Robolectric 4.18.1, androidx.test:core 1.7.0.
- **Build tool**: Gradle wrapper 9.9.4.

## 3. Latest-stable verification

Method: queried upstream registry metadata directly (no guessing):

- Google Maven: `https://dl.google.com/dl/android/maven2/<group>/<artifact>/maven-metadata.xml`
- Maven Central: `https://repo1.maven.org/maven2/<group>/<artifact>/maven-metadata.xml`
- Gradle wrapper: `https://services.gradle.org/versions/current`

Stable = no `alpha`, `beta`, `rc`, `dev`, `preview`, `snapshot`, `nightly`,
`canary`, `M*`, or `eap` qualifier. Highest remaining version per coordinate
was compared with the catalog. Result: **every direct dependency is already at
its latest stable version.**

### from -> to

| Group | Package / coordinate | From | To | Action |
|-------|----------------------|------|----|--------|
| Build plugins | `com.android.tools.build:gradle` (AGP) | 9.5.3 | 9.5.3 | none (already latest stable) |
| Build plugins | `org.jetbrains.kotlin:kotlin-gradle-plugin` | 2.5.0 | 2.5.0 | none |
| Build plugins | `com.google.devtools.ksp:symbol-processing-gradle-plugin` | 2.3.15 | 2.3.15 | none (see note) |
| Build plugins | `com.google.dagger:hilt-android` / Hilt plugin | 2.61 | 2.61 | none |
| Runtime DI | `androidx.hilt:hilt-navigation-compose` / `hilt-work` / `hilt-compiler` | 1.4.0 | 1.4.0 | none |
| Runtime | `androidx.compose:compose-bom` | 2026.12.00 | 2026.12.00 | none |
| Runtime | `androidx.compose.material3:material3-adaptive-navigation-suite` | 1.5.0 | 1.5.0 | none |
| Runtime | `androidx.core:core-ktx` | 1.19.1 | 1.19.1 | none |
| Runtime | `androidx.activity:activity-compose` | 1.13.0 | 1.13.0 | none |
| Runtime | `androidx.lifecycle:*` (runtime-compose, viewmodel-compose, process) | 2.11.1 | 2.11.1 | none |
| Runtime | `androidx.navigation:navigation-compose` | 2.10.2 | 2.10.2 | none |
| Runtime | `androidx.room:*` | 2.8.5 | 2.8.5 | none |
| Runtime | `com.android.tools:desugar_jdk_libs` | 2.1.5 | 2.1.5 | none |
| Runtime | `androidx.media3:*` (exoplayer, hls, ui, effect, datasource-okhttp, cast) | 1.11.1 | 1.11.1 | none |
| Runtime | `androidx.work:work-runtime-ktx` | 2.12.0 | 2.12.0 | none |
| Runtime | `androidx.datastore:datastore-preferences` | 1.3.0 | 1.3.0 | none |
| Runtime | `androidx.paging:*` (runtime, compose) | 3.5.3 | 3.5.3 | none |
| Runtime | `org.jetbrains.kotlinx:kotlinx-coroutines-*` | 1.11.0 | 1.11.0 | none |
| Runtime | `org.jetbrains.kotlinx:kotlinx-serialization-json` | 1.13.0 | 1.13.0 | none |
| Runtime | `com.squareup.okhttp3:*` (okhttp, logging, mockwebserver, tls) | 5.5.1 | 5.5.1 | none |
| Runtime | `io.coil-kt.coil3:*` (compose, network-okhttp) | 3.7.0 | 3.7.0 | none |
| Runtime | `com.google.zxing:core` | 3.5.4 | 3.5.4 | none |
| Runtime | `androidx.tv:tv-material` | 1.1.0 | 1.1.0 | none |
| Runtime | `androidx.tvprovider:tvprovider` | 1.1.0 | 1.1.0 | none |
| Runtime | `androidx.mediarouter:mediarouter` | 1.9.0 | 1.9.0 | none |
| Runtime | `com.google.android.gms:play-services-cast-framework` | 23.0.0 | 23.0.0 | none |
| Test | `junit:junit` | 4.13.2 | 4.13.2 | none |
| Test | `androidx.test.ext:junit` | 1.3.0 | 1.3.0 | none |
| Test | `androidx.test.espresso:espresso-core` | 3.7.0 | 3.7.0 | none |
| Test | `org.robolectric:robolectric` | 4.18.1 | 4.18.1 | none |
| Test | `androidx.test:core` | 1.7.0 | 1.7.0 | none |
| Build tool | Gradle wrapper | 9.9.4 | 9.9.4 | none (`current: true`) |

No dependency version changed. Therefore there are no dependency-group commits:
the milestone carries only this report.

## 4. Skipped newer versions and reasons

All newer versions found are pre-releases and are skipped per the
"latest stable only" rule:

| Package | Newer pre-releases skipped |
|---------|----------------------------|
| AGP | 9.6.0-alpha07 … alpha09 |
| Kotlin | 2.5.0-Beta2, 2.5.0-RC, 2.5.0-RC2 |
| Hilt extensions | 1.4.0-alpha01, 1.4.0-beta01, 1.4.0-rc01 |
| Material3 adaptive | 1.5.0-rc01, 1.6.0-alpha01, 1.6.0-alpha02 |
| core-ktx | 1.20.0-alpha01, 1.20.0-rc01 |
| activity-compose | 1.14.0-alpha01 … alpha03 |
| lifecycle | 2.12.0-alpha05 … alpha07 |
| Media3 | 1.12.0-alpha02, 1.12.0-beta01, 1.12.0-rc01 |
| WorkManager | 2.12.0-alpha01, 2.12.0-beta01, 2.12.0-rc01 |
| DataStore | 1.3.0-alpha10, 1.3.0-alpha11, 1.3.0-rc01 |
| Paging | 3.6.0-alpha01 |
| kotlinx-coroutines | 1.11.0-rc01, 1.11.0-rc02 |
| tv-material | 1.1.0-alpha01, 1.1.0-beta01, 1.1.0-rc01 |
| tvprovider | 1.1.0-alpha01, 1.1.0-beta01 |
| JUnit 4 | 4.13-beta-3, 4.13-rc-1, 4.13-rc-2 |
| androidx.test.ext:junit | 1.4.0-alpha01, 1.4.0-alpha03, 1.4.0-alpha04 |
| Espresso | 3.8.0-alpha01, 3.8.0-alpha03, 3.8.0-alpha04 |
| Robolectric | 4.18-beta-1, 4.19-beta-1 |
| androidx.test:core | 1.8.0-alpha01, 1.8.0-alpha03, 1.8.0-alpha04 |
| mediarouter | 1.9.0-alpha02, 1.9.0-beta01, 1.9.0-rc01 |

Notes:

- **KSP**: Google Maven's copy of
  `com.google.devtools.ksp:symbol-processing-gradle-plugin` is stale (last
  updated 2021, max 1.5.30-1.0.0). Maven Central has the current line and
  `2.3.15` (last updated 2026-12-02) is the latest stable, matching the
  catalog.
- No EOL/unmaintained direct dependencies were found.
- No lockfile exists to delete or hand-edit; transitive updates are handled by
  Gradle resolution and were not hand-pinned.

## 5. Verification gate (no-change run)

Even with zero upgrades, the milestone gate was re-run on the base commit to
confirm green state before Milestone 4:

```bash
./gradlew testDebugUnitTest --rerun-tasks
```

Result: **BUILD SUCCESSFUL in 1m 28s**, 77 tasks executed.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 10 | 38 | 0 | 0 | 0 |
| `:core` | 90 | 441 | 0 | 0 | 0 |
| **Total** | **100** | **479** | **0** | **0** | **0** |

Matches the Milestone 2 baseline exactly (479 tests, no red tests).

### Benchmark command

```bash
./gradlew :core:testDebugUnitTest --rerun-tasks --tests '*CoreBenchmarks*' --tests '*RoomBenchmarks*' -i
```

Result: **BUILD SUCCESSFUL in 49s**, warmup 1–2, runs 5 per benchmark.

| Benchmark | M2 median ms | M3 median ms | M3 variance ms² | M3 SD ms |
|-----------|-------------:|-------------:|----------------:|---------:|
| m3u 15k channels | 34.29 | 34.16 | 89.02 | 9.43 |
| xmltv 40k programmes | 48.73 | 48.26 | 85.99 | 9.27 |
| timeshift ring 64 segments | 3.64 | 3.80 | 0.04 | 0.21 |
| memory store 100 × 512KB | 0.14 | 0.13 | 0.01 | 0.08 |
| cut 32MB one copy | 4.77 | 7.78 | 8.85 | 2.97 |
| cut 32MB triple copy | 12.36 | 13.30 | 2.70 | 1.64 |
| catalog streamsOfPlaylist 20k | 176.27 | 170.01 | 80.41 | 8.97 |
| catalog paging first page 20k | 45.95 | 46.18 | 150.82 | 12.28 |
| catalog paging quality 20k | 711.95 | 687.51 | 233.32 | 15.27 |
| catalog paging search HD 20k | 30.81 | 31.39 | 0.43 | 0.66 |
| zapping streamsOfPlaylist+scan 20k | 170.46 | 168.39 | 22.79 | 4.77 |
| zapping findByNumber scan 20k | 1.85 | 1.67 | 4.12 | 2.03 |
| zapping next indexOfFirst 20k | 1.08 | 2.96 | 0.61 | 0.78 |
| zapping neighbours DAO 20k | 17.57 | 17.26 | 0.07 | 0.27 |
| catalog import 20k streams | 1078.08 | 1080.53 | 659.46 | 25.68 |
| epg observeNowPlaying 20k | 1.85 | 2.87 | 0.03 | 0.16 |
| epg upcoming nowNext 20k | 0.54 | 0.89 | 0.01 | 0.10 |
| epg currentProgram 20k | 0.47 | 0.57 | 0.01 | 0.11 |
| epg import 20k append+swap | 584.34 | 587.15 | 220.41 | 14.85 |

No dependency change was made, so differences are normal run-to-run noise
(microsecond-scale cases and the shared-host `cut 32MB one copy` measurement
have the largest relative variance); all large workloads match the baseline.
