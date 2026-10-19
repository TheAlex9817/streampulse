# Code review and hardening

Objective: a complete review of the app with agents, looking for errors, bugs and improvements, and then applying them.
Branch: `main` (work-unit commits, pushed after each).
Delivery strategy: `ask-on-risk` (the budget is forecast per task; chained PRs only if a slice exceeds it).
Test runner: `./gradlew :app:assembleDebug :app:testDebugUnitTest` (Java 21 at `/home/linuxbrew/.linuxbrew/opt/openjdk@21`).

## Specs

- S1: "Haz una revision completa con agentes en busca de errores, bugs y mejoras y los aplicas" — the review must cover the whole app, not one screen.
- S2: The review must be run with agents, and their findings must be applied, not only reported.
- S3: Every applied fix must keep the app building with zero warnings and the unit tests green.
- S4: Every applied fix must be verified on the Shield TV (`192.168.1.10:5555`) where it touches TV behaviour.
- S5: Findings that cannot be proven from the code are not applied; they are listed as open questions.
- S6: Scope must not expand into new features. Only defects, regressions, crashes, data risks and clear improvements.

## Findings ledger

Four read-only review passes (data, player, UI/TV, platform) produced 43 findings. The parent verified each against the code before accepting it. 38 are applied, 5 are deferred.

### Accepted and applied

| ID | Sev | Area | Fix |
|---|---|---|---|
| D1 | CRITICAL | backup | Export favourites and reminders, remapping the playlist index to the restored ids |
| D2 | CRITICAL | backup | Restore without wiping first: keep the old rows until the new ones are in place, report a failure instead of aborting halfway |
| D3 | CRITICAL | stalker | A dead portal must raise, not return an empty list; the previous channels survive |
| D4 | HIGH | import | An empty parse must not delete the catalogue |
| D9 | MEDIUM | backup | Export and delete every playlist, not only the enabled ones; drop the stale profiles too |
| D10 | MEDIUM | backup | The Stalker MAC must survive a restore |
| D11 | MEDIUM | backup | `ThemeMode`/`OutputFormat` parse with a fallback instead of `valueOf` |
| D13 | MEDIUM | epg | Replace the programmes inside the window so a shifted start time does not leave a stale row |
| D15 | LOW | epg | The EPG search query aliases the channel logo twice; the programme icon wins |
| D7 | MEDIUM | workers | `runCatching` must not swallow `CancellationException` |
| D5 | HIGH | stalker | Follow the portal pagination instead of stopping at page 1 |
| D6+F1 | HIGH | recording | Stop must cancel the OkHttp call; a cancelled download must stop writing |
| F4 | MEDIUM | recording | A failed recording must not stay in the list as a broken file |
| P8 | MEDIUM | recording | The recording stops when the channel changes, and the button follows the real state |
| P7 | MEDIUM | player | The zap list follows the category the viewer is browsing |
| P9 | MEDIUM | player | The `PlayerView` is detached from the player it is given |
| P10 | MEDIUM | player | The timeshift slider keeps the value the viewer is dragging |
| P11 | LOW | player | `release()` is idempotent and the wrapper refuses to work after it |
| P12 | LOW | player | The rebuffer threshold sits below the minimum buffer |
| P5 | MEDIUM | player | The on-disk cache is either wired or removed; dead weight is not acceptable |
| P6 | MEDIUM | player | `prepare()` resets the resolution and the live flag |
| P1 | HIGH | player | The picker entries are built once, not on every recomposition |
| P2 | HIGH | player | The channel list keeps its scroll position while the viewer browses it |
| P3 | HIGH | player | "Try another source" advances to a genuinely different source |
| P4 | HIGH | player | A cancelled EPG lookup cannot overwrite the programme of the next channel |
| U1 | CRITICAL | settings | The parental PIN field shows the stored PIN and only writes when it was edited |
| U2 | MEDIUM | settings | The buffer slider shows the stored value and only writes when it was edited |
| U3 | HIGH | favourites | Favourites work with "All playlists" selected |
| U4 | MEDIUM | hero | The hero is cleared when the favourites filter changes |
| U5 | MEDIUM | search | The search screen stops flashing "no results" during the debounce |
| U6 | MEDIUM | paging | The lazy lists use `itemKey` instead of a hand-rolled `peek` |
| U7 | MEDIUM | hero | The header leaves the grid a full card height on a 1080p TV |
| U8 | MEDIUM | poster | The focused card lifts once, not twice |
| U9 | MEDIUM | epg | The mapping dialog reuses the now-playing map instead of one query per channel |
| U10 | LOW | layout | The overscan is applied vertically too |
| U11 | LOW | playlists | The message is consumed even when the viewer leaves the screen |
| U12 | LOW | playlists | The messages resolve through the string resources |
| U13 | LOW | settings | The spacer has a height |
| F2 | HIGH | platform | `POST_NOTIFICATIONS` is requested, so the reminders reach the viewer |
| F3 | MEDIUM | platform | A manual guide sync works even when the automatic one is off |
| F5+D12 | MEDIUM | platform | The blocking sync query is gone |
| F6 | LOW | platform | The stale foreground-service permissions are removed |
| F7 | LOW | platform | The backup rules exclude the recordings and the credentials |
| F8 | LOW | platform | The notification uses a monochrome icon |
| F9 | LOW | platform | The relative day names resolve through the string resources |

### Deferred, with the reason

| ID | Why it is not applied now |
|---|---|
| D8 | Paginating `get_live_streams` changes the import contract of the Xtream API and needs a live panel to validate. |
| D14 | The unique index lacks `kind`. Fixing it properly needs a schema migration; changing the M3U uid would orphan the favourites already stored. |
| U8-Q4 | Whether the neighbour paints over the focus ring depends on the draw order inside the grid; the double scale is removed anyway. |
| F-Q1 | Whether the desugared `java.time` carries the locale data for the date patterns cannot be settled from the code. |
| F-Q3 | The destructive fallback is intentional for an unreleased schema; the question is a product decision. |

## Tasks

- T1 (S1, S2) Route: delegated — four parallel read-only review passes over disjoint areas of the app. Status: done.
- T2 (S2) Route: inline — merge the four ledgers, discard unproven findings, rank the rest by severity. Status: done.
- T3 (S3, S6) Route: delegated — four parallel writers over four disjoint edit surfaces, then the parent reconciled the shared files. Status: done.
- T4 (S3, S4) Route: inline — build, unit tests, install on the Shield, smoke test the changed paths. Status: done.

## Log

- L1 (2026-10-19): "Haz una revision completa con agentes en busca de errores, bugs y mejoras y los aplicas"
- L2 (2026-10-19): Route chosen: four `gentle-ai-explore` review passes in parallel over disjoint areas (data, player, UI/TV, platform). The inline evidence budget does not cover a whole-codebase audit, so the mapping trigger fires and the review is delegated.
- L3 (2026-10-19): Two review passes failed with "OpenCode's free models aren't available from your current network" and one with a rate limit. The user authorised picking the free model, and the passes were relaunched with `opencode/minimax-m3.1-flash-free`, `opencode/deepseek-v4.1-flash-free` and `opencode/glm-5.3-flash-free`.
- L4 (2026-10-19): 43 findings merged. 38 accepted, 5 deferred with a reason. D6/F1 and F5/D12 were reported by two independent reviewers and are the strongest.
- L5 (2026-10-19): Four writer units launched in parallel over four disjoint edit surfaces: data safety, favourites/settings/notifications, player/recording, and the Compose/TV polish. The parent owns git and runs the single seam check at the end.
- L6 (2026-10-19): The seam check found three compile errors from the parallel units (a duplicated import, a `context` out of scope and a test that formatted a `Long`) and one Room warning about a column that no longer exists. The parent fixed all four.
- L7 (2026-10-19): The parent closed two items the units could not: the favourites needed a composite key because the uid is only unique inside a playlist, and the guide search still read the programme icon.
- L8 (2026-10-19): The Shield blocked the focus for a whole smoke-test run. The trace showed the main thread idle and the display asleep, and the same behaviour appeared on the base commit: the screen had gone to sleep, not a regression.
- L9 (2026-10-19): The smoke test found a real defect the units introduced: stopping a recording deleted the capture. The stop now keeps the bytes and renames them into a finished file, and the download is verified to stop growing.
- L10 (2026-10-19): The card titles of the first row were still below the fold after the header was shortened, because the grid gives every column the leftover width. The television cell is narrower now: a row of five posters fits with its titles.
- L11 (2026-10-19): Five work-unit commits, each one compiling on its own: the data safety, the favourites, the player and the recording, the settings and the notifications, and the television polish. The unit tests went from 28 to 57, with no failures and no warnings.
- L12 (2026-10-19): Engram mirror pending: the Engram server rejects writes with "could not resolve an authoritative OpenCode runtime session". This document stays the source of truth until it recovers.
