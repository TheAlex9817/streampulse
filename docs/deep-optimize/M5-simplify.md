# Deep Optimize — Milestone 5: Simplify

**Task**: T6 (deep-optimize Milestone 5 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `570bcc7` (Milestone 4b — XMLTV channel count test)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M1-map.md`

## 1. Goal

Remove dead declarations, duplicate imports and duplicated helpers across
`app/` and `core/` without changing public signatures, persisted formats,
schemas, or observable behavior. Every step was kept behind tests:
characterization tests for new shared components/helpers were written and run
green before the old copies were deleted, and existing tests pin the
`TimeFormat` and archive-window refactors.

## 2. Dead declarations removed or rewired

| Item | Action | Evidence |
|------|--------|----------|
| `LiveTvViewModel.currentProgram` | Removed unused wrapper; no caller in `app/` or tests | `grep -rn currentProgram app/src` finds only `EpgMappingDialog`'s callback parameter; `EpgRepository`/`EpgDao.currentProgram` remains because it is used by tests/benchmarks and the repository API |
| `MultiviewScreen.focusedSlot` | Removed unused state variable and stale focus comment; dropped `mutableIntStateOf` import | only declaration existed; grep for `focusedSlot` now empty |
| `ReminderWorker.playUri` | Removed unused private helper | only declaration existed; `toUri` is still used by `reminderNotification` |
| `AppShell.DOCK_MIN_WIDTH_DP` | Removed unused private constant and its comment | only declaration existed |
| `PlaylistImporter.catchupDaysOf` | Map flagged it as dead (only `CatchupWindowTest` called it). Rewired `toDraft` to use the existing `catchupDaysOf` helper instead of deleting it, so the archive rule stays single-sourced and the existing 3 archive-window tests keep pinning production behavior | `PlaylistImporter.kt:428`; `CatchupWindowTest` (3 tests) green |
| Duplicate import `fillMaxHeight` in `GuideScreen.kt` | Removed one duplicate | compiler + import audit |
| Unused imports across 19 files | Removed 70 import lines (net +9 in changed files, including new shared imports) | unused-import audit; compile + tests green |

## 3. Duplicated helpers consolidated

| Duplication | New shared unit | Consumers |
|-------------|-----------------|-----------|
| Identical 40 dp selectable pill (`FilterPill`) in `LiveTvScreen` and `SearchScreen` | `app/.../feature/common/FilterPill.kt` (`internal`, supports optional icon) | `LiveTvScreen`, `SearchScreen`; pinned by `FilterPillTest` (2 tests) |
| Duplicate channel-picker dialogs in `MultiviewScreen.ChannelPickerDialog` and `FloatingWindows.FloatingPickerDialog` | `app/.../feature/live/ChannelPickerDialog.kt` (`internal`); `FloatingPickerDialog` keeps its public signature as a thin wrapper | `MultiviewScreen`, `PlayerScreen` via `FloatingPickerDialog`; pinned by `ChannelPickerDialogTest` (1 test) |
| 3 identical `randomToken()` implementations and 2 identical LAN bind blocks; private `QrImportServer.localIpv4` duplicate of `LanAddress.localIpv4` | `app/.../core/sync/LanHttp.kt`: `lanToken()` (same `SecureRandom` 16-byte / 32 lowercase-hex algorithm) and `bindLanSocket(ip, backlog)`; `QrImportServer` uses `LanAddress.localIpv4()` | `ChannelEditorServer`, `LanSyncServer`, `QrImportServer`; pinned by `LanHttpTest` (3 tests) |
| `TimeFormat.dayLabelRes` and non-resource `dayLabel` repeated the today/tomorrow/yesterday date comparison | private `TimeFormat.relativeDay(epochMillis)` | `TimeFormatTest` + `TimeFormatDayLabelTest` unchanged and green |

No public function signature, database schema/migration, backup JSON, playlist/EPG
format, or auth contract was changed. The LAN token algorithm is byte-for-byte
the same algorithm, only moved to one helper.

## 4. Verification

### Characterization tests before rewiring

```bash
./gradlew :app:testDebugUnitTest \
  --tests '*FilterPillTest*' \
  --tests '*ChannelPickerDialogTest*' \
  --tests '*LanHttpTest*' --offline
```

Result: **BUILD SUCCESSFUL** (6 tests: 2 + 1 + 3) before the old call sites
were switched over.

### Full unit suite

```bash
./gradlew :app:testDebugUnitTest :core:testDebugUnitTest --offline
```

Result: **BUILD SUCCESSFUL in 1m 11s**, 77 actionable tasks.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 16 | 47 | 0 | 0 | 0 |
| `:core` | 96 | 460 | 0 | 0 | 0 |
| **Total** | **112** | **507** | **0** | **0** | **0** |

Previous M4b green state was 109 classes / 501 tests (app 13 classes / 41 tests,
core 96 classes / 460 tests). This milestone adds 3 app test classes and 6 tests.

## 5. LOC delta

Command:

```bash
find app/src core/src -name '*.kt' | xargs wc -l
```

| Surface | Before M5 | After M5 | Delta |
|---------|----------:|---------:|------:|
| `app/src/main` | 15,920 | 15,808 | **-112** |
| `core/src/main` | 16,106 | 16,098 | **-8** |
| **Main total** | **32,026** | **31,906** | **-120** |
| `app/src/test` | 1,182 | 1,330 | +148 |
| `core/src/test` | 7,648 | 7,648 | 0 |
| **Test total** | **8,830** | **8,978** | **+148** |
| **Grand total** | **40,856** | **40,884** | +28 |

Main production code is 120 lines shorter; the test delta is the 3 new
characterization test files (6 tests). Grand total grows 28 lines only because
those tests pin the extracted helpers.

## 6. Reviewed and intentionally not merged

- `GuidePill`, `LayoutPill`, and `SeasonPill` look similar to `FilterPill` but
  differ in focus contract/visual treatment (`focusRing` vs `tvFocusable`,
  transparent vs tonal unselected background, mono vs label typography). Merging
  them would be a visual behavior change, not a pure simplification.
- HTTP response/request loops in `ChannelEditorServer`, `QrImportServer`,
  `LanSyncServer`, `TimeshiftServer`, `RemoteServer` differ in headers/status
  handling and socket ownership; unifying them needs its own behavioral tests
  and is deferred to the performance/polish pass.
- `RecordingManager` and `ScheduledRecordingWorker` download loops share shape
  but differ in cancellation, window-end, and flush semantics; not merged
  without dedicated tests.
- `SearchViewModel`'s three paged flows are repetitive; a helper extraction has
  no existing behavior test for paging collectors, so it was left untouched to
  honor the test-first rule.
- No performance claims are made in this milestone; measured work belongs to
  Milestone 6 with before/after benchmarks.
