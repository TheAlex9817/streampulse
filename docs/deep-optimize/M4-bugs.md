# Deep Optimize — Milestone 4: Bugs & Edge Cases

**Task**: T4 (deep-optimize Milestone 4 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `1dbef01` (Milestone 3 dependency inventory)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M1-map.md`

## 1. Goal

Fix the high-confidence correctness bugs from the Milestone 1 map, each pinned
by a failing test (RED) before its fix and passing (GREEN) afterwards, without
changing public API signatures, persisted formats or database schemas.

No schema migration, backup JSON field, playlist/EPG format or security code was
changed. Public methods were preserved; only additive overloads (`FavouriteDao`/
`FavouriteRepository.isFavourite`/`delete` with `kind`) and internal helpers
(`EpgStaging.mark/discardAfter/merge`, `LiveWindowMachine.onStarted`) were added.

## 2. Bugs fixed

| # | Bug | Fix | Test(s) |
|---|-----|-----|---------|
| 1 | Favourites ignored `kind` in runtime toggle/set/delete, so live and movie with the same uid collided | Kind-aware DAO delete/lookup and repository operations using `stream.kind`; old signatures kept | `FavouriteRepositoryTest` (4 tests) |
| 2 | `RefreshPlaylistsWorker` compared failures to count of ALL playlists (disabled ones prevented retry) and ignored `epg.sync` failures | Track attempted playlist ids (only enabled for periodic work), count a failed guide sync against its playlist, retry only when every attempted playlist failed | `SyncWorkersTest` (4 tests) |
| 3 | On-demand guide sync skipped disabled playlists in both workers | Target-id lookups use `playlist(id)` directly after explicit request; periodic path still uses enabled playlists only | `SyncWorkersTest` |
| 4 | EPG multi-source sync: failed source could leave buffered/staged partial rows in the swap; primary 304 + extra loaded wiped the primary guide; validators were stored before swap; duplicate keys rolled back the swap | Per-source staging watermark + `discardAfter` on failure and buffer clear; `merge` (no window delete) when primary was 304; validators applied only after a successful swap/merge; `INSERT OR REPLACE` in swap/merge; staging `mark/discardAfter/merge` helpers | `EpgImporterTest` (5 tests) |
| 5 | Backup restore always wiped watch history (even for a backup without profiles) and profile/playlist/favourite/reminder replacement was not atomic | Clear watch history only when the backup replaces profiles; move profile replacement, guarded history clear, old-playlist cleanup and favourite/reminder restore into one Room transaction | `BackupRestoreTest` (2 tests) |
| 6 | Live TV screen ran two resume effects with independent flags, opening the last channel twice | One shared resume gate in `LiveTvViewModel` (`streamToResume` delegates) and one `LaunchedEffect` in `LiveTvScreen` | `LiveTvViewModelResumeTest` |
| 7 | Episode switch left previous live `_stream` in place and did not cancel EPG/channel-list/stats jobs or guard series metadata launches | Clear `_stream`, cancel stale jobs, guard series metadata with target-id check and a cancellable job | `PlayerViewModelEpisodeTest` |
| 8 | Replacing the active Multiview tile kept observing the released player | Call `setActive(target)` when the replaced tile is the active one | `MultiviewViewModelObserverTest` |
| 9 | Per-channel `forceSoftwareDecoder` was overwritten by the nested `play(url, ...)` call | Shared private `playInternal` taking the resolved `useSoftwareOnly` flag; both public overloads preserved | `IptvPlayerSoftwareDecoderTest` (2 tests) |
| 10 | `TimeshiftProxy.start()` called `stop()` and left `LiveWindowMachine` permanently `Stopped` | Added `LiveWindowMachine.onStarted()` and call it after `stop()` in `start()`; stopped sessions still cannot be revived by late callbacks | `TimeshiftProxyTest`, existing `LiveWindowMachineTest` |

## 3. RED evidence (before fixes)

Test harnesses can compile against the pre-fix signatures; all failures below
are assertions/exceptions from the production bugs, not compile errors.

### Core targeted RED

Command:

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*FavouriteRepositoryTest*' \
  --tests '*SyncWorkersTest*' \
  --tests '*EpgImporterTest*' \
  --tests '*BackupRestoreTest*' \
  --tests '*TimeshiftProxyTest*' \
  --tests '*IptvPlayerSoftwareDecoderTest*' \
  --tests '*EpgStagingTest*' --offline
```

Key output (`20 tests completed, 15 failed`):

```text
EpgImporterTest > duplicate programme keys do not roll back the swap FAILED
    android.database.sqlite.SQLiteConstraintException
EpgImporterTest > rows parsed from a failed source are not swapped in FAILED
    java.lang.AssertionError at EpgImporterTest.kt:133
EpgImporterTest > a 304 primary keeps its guide when an extra source loads FAILED
    java.lang.AssertionError at EpgImporterTest.kt:120
EpgImporterTest > a guide that was not swapped keeps the previous validator FAILED
    org.junit.ComparisonFailure at EpgImporterTest.kt:147
FavouriteRepositoryTest > toggling the live favourite does not delete the movie one FAILED
FavouriteRepositoryTest > toggling a movie leaves the live favourite with the same uid FAILED
FavouriteRepositoryTest > removing a movie favourite keeps the live one FAILED
FavouriteRepositoryTest > kind-aware observe keeps the two rows apart FAILED
IptvPlayerSoftwareDecoderTest > a channel forcing software decoding keeps the flag after play FAILED
TimeshiftProxyTest > a refused upstream after start redirects to the real stream FAILED
SyncWorkersTest > an on-demand guide sync reaches a disabled playlist FAILED
SyncWorkersTest > all failing enabled playlists retry even when a disabled one exists FAILED
SyncWorkersTest > a guide sync failure counts towards the worker retry FAILED
SyncWorkersTest > an on-demand refresh syncs the guide of a disabled playlist FAILED
```

The backup test class initially had a Kotlin return-type setup error in the new
test fixture; after making `@Before` return `Unit` (no production change) the
real RED run was:

```bash
./gradlew :core:testDebugUnitTest --tests '*BackupRestoreTest*' --offline
```

```text
BackupRestoreTest > a restore that fails while replacing profiles leaves the old profile list FAILED
    java.lang.AssertionError: partial restore left extra profiles: [Old, Restored]
BackupRestoreTest > a settings-only restore keeps the device watch history FAILED
    java.lang.AssertionError: watch history is device-only and must survive a backup without profiles
2 tests completed, 2 failed
```

### App targeted RED

Command:

```bash
./gradlew :app:testDebugUnitTest \
  --tests '*LiveTvViewModelResumeTest*' \
  --tests '*PlayerViewModelEpisodeTest*' \
  --tests '*MultiviewViewModelObserverTest*' --offline
```

Key output (`3 tests completed, 3 failed`):

```text
LiveTvViewModelResumeTest > the resume channel is offered exactly once FAILED
    java.lang.AssertionError: the second resume path must not reopen the same channel expected null, but was:<Stream(...)>
PlayerViewModelEpisodeTest > switching to an episode clears the previous live stream FAILED
    java.lang.AssertionError: episode playback must clear the previous live stream expected null, but was:<Stream(...)>
MultiviewViewModelObserverTest > replacing the active tile observes the new player FAILED
    java.lang.AssertionError: the PiP observer stayed attached to the released player
```

The Multiview test first needed its aspect-ratio comparison corrected because
`android.util.Rational` keeps a 1000 denominator (harness fix only); the rerun
failed on the production assertion above.

## 4. GREEN evidence (after fixes)

Targeted core suite:

```bash
./gradlew :core:testDebugUnitTest \
  --tests '*FavouriteRepositoryTest*' --tests '*SyncWorkersTest*' \
  --tests '*EpgImporterTest*' --tests '*BackupRestoreTest*' \
  --tests '*TimeshiftProxyTest*' --tests '*IptvPlayerSoftwareDecoderTest*' \
  --tests '*EpgStagingTest*' --tests '*LiveWindowMachineTest*' --offline
```

Result: **BUILD SUCCESSFUL in 56s**.

Targeted app suite:

```bash
./gradlew :app:testDebugUnitTest \
  --tests '*LiveTvViewModelResumeTest*' \
  --tests '*PlayerViewModelEpisodeTest*' \
  --tests '*MultiviewViewModelObserverTest*' --offline
```

Result: **BUILD SUCCESSFUL in 1m 17s**.

Full suite:

```bash
./gradlew testDebugUnitTest --offline
```

Result: **BUILD SUCCESSFUL in 1m 10s**, 77 tasks.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 13 | 41 | 0 | 0 | 0 |
| `:core` | 96 | 459 | 0 | 0 | 0 |
| **Total** | **109** | **500** | **0** | **0** | **0** |

Milestone 3 baseline was 100 classes / 479 tests (38 app + 441 core). This
milestone adds 9 test classes and 21 tests (3 app + 18 core).

## 5. Verification notes

- No Room entity or schema changed; `core/schemas/.../AppDatabase/` has no diff.
- Backup JSON serialization model (`Backup*` types) is unchanged.
- Public API signatures preserved; new DAO/repository overloads are additive.
- Tests exercise real in-memory Room (Robolectric), real MockWebServer HTTP
  sources, a real Compose/Media3 `IptvPlayer` instance under Robolectric, and
  real `TimeshiftProxy` loopback sockets.
