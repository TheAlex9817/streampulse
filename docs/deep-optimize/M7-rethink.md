# Deep Optimize — Milestone 7: Rethink (proposal only)

**Task**: T8 (deep-optimize Milestone 7 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `8187aaa` (Milestone 6 — performance)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M1-map.md`, `M2-baseline.md`, `M6-performance.md`

> **Status: proposal, not implemented.** No production source file was changed in
> this milestone. Everything below needs the operator's explicit approval before
> any line of it is built. Persisted-format changes (Room schema/migrations) and
> public-API changes are called out per proposal and are **not** allowed under the
> current task constraints without that approval.

## 1. Goal and method

The question is not "what can we shave next?" but: **with unlimited time, how
would this architecture be built from scratch, and does that rebuild beat the
current design by enough to justify its migration cost?**

Method:

1. Re-read the current design on the real files (import, EPG, timeshift,
   playback state, navigation) and the measured baseline from M2/M6.
2. Sketch the target architecture as if there were no legacy: what owns what,
   which boundaries are natural, where the failure and cancellation edges are.
3. Compare each area against the current implementation with explicit
   tradeoffs, migration cost and the benchmark that would prove the change.
4. Recommend an order and stop. No code until approval.

The measured starting point (same session, same machine, M2/M6 commands):

| Measured path | Current cost | Source |
|---------------|-------------:|--------|
| catalog import 20k streams (SQLite insert only, no network) | ~1081–1111 ms | M2/M6 `RoomBenchmarks` |
| EPG 20k append + swap | ~566–584 ms | M2/M6 `RoomBenchmarks` |
| catalog paging quality 20k | ~223 ms (was 683 ms) | M6 |
| zapping `streamsOfPlaylist + scan` 20k | ~172–213 ms | M2/M6 |
| in-memory zap selection once list is cached | ~1–3 ms | M6 |
| `observeNowPlaying` 20k | ~2.5–2.8 ms | M6 |

These numbers describe the **current** design. No number below is a projection
of a future gain: every proposal states the benchmark it would have to beat and
the measurement that would accept it.

## 2. Current shape in one paragraph

A single Activity hosts a Compose `NavHost`; each player screen owns a
`PlayerViewModel` that creates an `IptvPlayer` (ExoPlayer + cast + timeshift
proxy), collects its state, and publishes commands into a process-global
`PlaybackHandle` object that the foreground service, the media session, the
remote-control server and the remote screen read. Imports run network + parse
inside a Room write transaction and build several full 20k-row collections in
memory before writing. The EPG builds a staging table and swaps the whole
playlist window in one transaction at the end. Timeshift is an in-process
loopback HLS server fed by a byte-level MPEG-TS cutter; it is the only mechanism
that keeps DVR + one upstream connection on a provider that refuses a second
stream, but it also hides the upstream URL from the playback ladder and from
Cast.

The dependencies themselves (Room/SQLite, Media3, Compose, Hilt) are the right
ones for this product. The rebuild proposals are about **ownership boundaries
and data flow**, not about replacing the stack.

## 3. Target architecture (unlimited time)

```
sources (M3U / Xtream / Stalker / XMLTV)
        │  HTTP on IO, conditional GET to a spool
        ▼
  ImportStage  ── temp/staging rows, bounded memory, resumable
        │  SQL diff (provider-owned columns only)
        ▼
  CatalogStore ── short apply transaction; stable provider order
        │
        ▼
  Guide generations ── per-playlist active pointer; atomic activation
        │
        ▼
  PlaybackSession (app-scoped, single owner)
   ├─ IptvPlayer / CastPlayer
   ├─ MediaSession + notification + remote
   ├─ TimeshiftSession (own cache dir, own upstream, own ring)
   └─ StateFlow<Transport> + StateFlow<MediaStats> + events
        │
        ▼
  Screens ── one immutable UI state per screen; thin presenters
  NavHost ── one instance, layout chrome around it, session survives routes
```

Three principles drive every proposal:

1. **One owner per mutable resource.** A database write, a player, a timeshift
   ring and a media session each get exactly one owner with an explicit
   lifetime. The current design's worst bugs (global handle clobbering, shared
   timeshift directory, staging races) are all "two owners" bugs.
2. **Long I/O never holds a writer lock.** Network, parse and guide download
   happen off the write transaction; the transaction only applies a known diff.
3. **Read paths stay cheap and stable.** Paging order is stored, not recomputed
   from nested SQL expressions; guide reads never see a half-swapped window;
   state flows are split by update rate so a 1 Hz stat does not wake the screen.

## 4. Rebuild proposals

### 4.1 Streaming import pipeline

**Current.** `PlaylistImporter.refresh()` wraps the entire import — network
calls included — in `db.withTransaction` (`PlaylistImporter.kt:67-73`). Xtream
authentication and stream lists (`:106-158`), the M3U download and parse
(`:168-219`) and the Stalker handshake (`:221-246`) all run while the SQLite
writer lock is held. M3U entries are accumulated into an `ArrayList`
(`:169`), then `groupBy` (`:206`), then per-kind `StreamDraft` lists
(`:267-285`), a `Map<String, Stream>` of every existing row (`:302`), a full
`ArrayList<Stream>` of incoming rows (`:325-381`), the diff (`CatalogWritePlan.kt:20-39`)
and finally chunked writes (`:387-391`). At 20k rows that is several full copies
of the catalogue alive at once, plus a lock held across seconds of network.
The comment at `:64-66` explains why the transaction is whole-playlist: LIVE,
MOVIE and SERIES used to commit separately. That is a correctness requirement
(atomic visibility), not a requirement to hold the lock during download.

**Rebuild.** Split into three units:

- `PlaylistFetch` — conditional HTTP to a spool (temp file or bounded pipe) on
  `Dispatchers.IO`; no database transaction. Parse with the existing streaming
  parser into a staging area, batching every N rows.
- `PlaylistStage` — a staging table (`CREATE TEMP TABLE ...` on the pinned
  transaction connection, or a persistent `import_streams` table if resumability
  is required). Rows carry `playlistId`, `kind`, `uid`, provider-owned columns
  and `ordinal`. Memory is O(batch), not O(catalogue).
- `PlaylistApply` — one short transaction: SQL diff between staging and
  `streams` by `(playlistId, kind, uid)`, then delete/insert/update only the
  provider-owned columns. The user-owned columns (`hidden`, `customName`,
  `manualNumber`, `tag`, offsets, languages, `customLogoPath`,
  `forceSoftwareDecoder`, `subtitleUri`, `showOnTvHome`) are never written from
  the provider path, which removes the current "copy them into incoming so
  equality works" coupling (`:365-378`) — add a new user column today and a
  refresh rewrites every row until the copy is remembered.

The whole-playlist atomic visibility is preserved by making the **apply**
transaction whole-playlist; the long work happens before it. On cancellation,
staging is discarded and the live catalogue is untouched, same as today.

**Tradeoffs.**

- Temp tables are per-connection and SQLite's `CREATE TEMP TABLE` is available
  on every supported API (3.18+). They avoid a schema migration. The cost:
  staging must stay inside the same pinned transaction as the apply, or use a
  persistent staging table (schema v29).
- A persistent staging table makes an interrupted import resumable and keeps
  memory flat across process death, but adds migration and cleanup. A temp
  table loses the download on process death — acceptable, since the current
  design loses it too.
- The SQL diff must express "update only if a provider column changed" without
  `UPDATE ... FROM` (SQLite 3.33; not safe at minSdk 26). On 3.18 the portable
  forms are correlated `UPDATE ... SET col = (SELECT ...)` or delete+insert of
  changed rows. That is more SQL, fewer Kotlin objects.
- A spool file on disk costs a few MB to tens of MB during import and must be
  deleted on every exit path.

**Migration cost.** Medium. Rewrite `PlaylistImporter.kt` (511 lines) into
fetch/stage/apply (~500–700 LOC across 3 files), keep `refresh(playlist)` and
`ImportResult` signatures. No schema change in the temp-table variant; one
migration in the persistent variant. The M1 map records **no direct tests** for
`PlaylistImporter`, so characterization tests (MockWebServer + in-memory Room)
must come first: 8–12 tests covering not-modified, empty answer, failure
mid-kind, cancellation, duplicate uid, and category creation.

**Acceptance measurement.** Extend `RoomBenchmarks` with (a) parse+stage of the
fixed 20k fixture and (b) apply-diff, plus a test that measures the longest
writer-lock hold with a concurrent reader. Baseline is the current
`catalog import 20k` (~1.08 s of insert work) and `streamsOfPlaylist 20k`
(~176 ms read). Gate: apply+diff must not regress the current total by more than
5%, and the writer lock must no longer span the simulated network delay.

**Verdict: adopt first.** Best value per risk: no persisted-format change, no
public API change, isolated to `:core`, and it fixes the largest structural
problem in the app.

### 4.2 Staged diff writes and stable channel order

**Current.** `planWrites` compares whole `Stream` entities
(`CatalogWritePlan.kt:20-39`). The incoming row sets `sortIndex = index`
(`PlaylistImporter.kt:361`), i.e. the provider's array position. Insert one
channel at the top of a 20k list and every later row gets a new `sortIndex`;
`existing != stream` is true for all of them, so a one-channel change becomes
~20k `@Update` calls (25 columns each), WAL growth and paging invalidation. This
was invisible in M6 because the benchmark imports an unchanged fixture; the
first ordinal-shifting refresh is the expensive one. `@Update` also rewrites
user-owned columns it did not change, which is why the importer has to copy them
forward first.

**Rebuild.** Two separable decisions:

- **Stable order.** Persist a provider order that does not shift. Options:
  (a) keep the old `sortIndex` when the uid exists and assign gaps/new values
  only for inserted rows (sparse order, still `Int`, no schema change);
  (b) add a `providerOrder: Long` (or fractional key) next to the manual number;
  (c) order by `remoteId` where the provider defines one and keep `sortIndex`
  only for M3U. The target design treats **provider order** and **user order**
  as separate concerns: `sortIndex` is display order, `manualNumber` is the
  user's numbering, and neither is rewritten by an unrelated insert.
- **Narrow writes.** Diff only provider-owned columns. User-owned columns are
  excluded from the comparison and from the UPDATE statement. The current
  "copy them into incoming" trick disappears, and a new user setting cannot
  cause a mass rewrite.

**Tradeoffs.** Sparse order changes the meaning of stored `sortIndex` values;
existing user-visible order must be preserved exactly on migration. Option (b)
is the cleanest but is a schema migration (v29) and touches every paging ORDER
BY. Option (a) needs no schema but requires careful gap management (renumber
only when gaps run out, under a transaction). Narrow writes make the diff
correct but mean an update no longer rewrites a column the provider stopped
sending — which is desirable, but must be pinned by tests for "provider removes
a field".

**Migration cost.** Low–medium. If narrow writes alone: `CatalogWritePlan` plus
one DAO `UPDATE` statement, ~80–150 LOC, no schema. Stable order is a separate
change with its own migration if option (b). Needs a benchmark that refreshes a
fixture with one channel inserted at the front and counts writes — the existing
suite has no such test.

**Acceptance measurement.** New `RoomBenchmarks` row: import the 20k fixture,
then re-import it with one channel inserted at position 0; assert the number of
updated rows is O(1), not O(n), and measure apply time. That is the proof the
proposal needs.

**Verdict: adopt narrow writes now; stable order only with a measured fixture
and a migration plan.** The narrow-write half is correctness-adjacent and
schema-free. Sparse order is a behavior change in stored data and needs the
operator's sign-off.

### 4.3 EPG generation and swap

**Current.** `EpgImporter.sync()` clears the staging table, then downloads and
parses each source (`EpgImporter.kt:82-137`), flushing 1000-row batches through
`runBlocking` inside the parser callback (`:64-69`) and compiling a statement
per batch (`EpgStaging.kt:50-86`). At the end, `swap` deletes the playlist's
whole window and copies every staged row into `epg_programs` in one transaction
(`EpgStaging.kt:88-119`), then validators, a **global** prune and a count run
outside it (`EpgImporter.kt:174-185`). Multi-source failure handling and the
304-primary merge were fixed in M4 and are the right behavior; the shape is
still "rebuild the whole window".

**Rebuild.** Two levels:

- **Level A — no schema (incremental).** Replace the callback + `runBlocking`
  with a producer/consumer: parser on IO emits into a bounded `Channel`, one
  writer coroutine owns staging. Remove the full-window delete: delete only the
  `(playlistId, xmltvChannelId)` windows the new guide actually covers, then
  insert staged rows; leave untouched channels alone. Move validators, prune and
  count into the same transaction as activation so a crash cannot leave a
  guide that is half-current. Scope the prune explicitly to the playlist (today
  it is global, which is only correct while the history policy is global).
- **Level B — generation pointer (schema v29).** Add `generation` to
  `epg_programs` (or write each generation to its own table) plus
  `epg_active_generation(playlistId, generation)`. Activation is one row update;
  reads filter by active generation; old generations are deleted lazily. A
  failed or cancelled sync never touches the active guide, and reads never see a
  partially copied window.

**Tradeoffs.**

- Level A keeps the schema and is a clear win for memory, cancellation and lock
  time, but still copies every programme into `epg_programs` at activation.
  `INSERT OR REPLACE` also has to resolve unique-key collisions, which is why
  M4 needed it.
- Level B makes activation O(1) and makes "old guide readable while the new one
  builds" explicit instead of relying on the staging table. The cost: every EPG
  query grows a generation predicate and an index gets wider; disk usage
  temporarily doubles (the guide can be tens of MB); backup/restore and schema
  migration must account for the pointer. This is a persisted-format change and
  therefore **requires explicit operator approval**.
- A separate database file for generations looks attractive but is a trap:
  SQLite cannot commit atomically across attached databases in WAL mode, which
  is what Room uses. Do not split the guide into another DB file.
- The staging table has no index on `playlistId` (`EpgStagingRow.kt`), so every
  clear/watermark/swap scans staging. A v29 migration can add
  `epg_staging(playlistId)` cheaply; today that is a schema change, not an
  optimization we may ship unilaterally.

**Migration cost.** Level A: medium, 2 files (`EpgImporter`, `EpgStaging`),
~200–300 LOC, no schema, tests for cancellation/partial-source/304 already
exist and must stay green. Level B: medium–high, schema v29, every `EpgDao`
query, backup/restore and migration test, plus an operator decision on
temporary disk usage.

**Acceptance measurement.** Existing `epg import 20k append+swap` (~566 ms) plus
new benchmarks for parse+stage vs activation, peak heap during a 200k-programme
run, and a cancellation test that asserts the previous guide remains readable.
Level B must also measure read cost (`observeNowPlaying`, `nowNext`) before and
after the generation predicate.

**Verdict: Level A adopt; Level B approval-gated.** Level A is a structural
improvement with no format change. Level B is the "unlimited time" answer but
its benefit (O(1) activation, no half-visible window) is only worth the schema
risk if guide size or sync frequency grows.

### 4.4 Timeshift

**Current.** `IptvPlayer.startTimeshift()` builds a `TimeshiftProxy` per play
with the hardcoded `cacheDir/timeshift` (`IptvPlayer.kt:556-575`), which reads
the upstream once and serves an HLS playlist from a loopback HTTP server
(`TimeshiftProxy.kt:58-118`, `TimeshiftServer.kt:43-46`). Segments are cut at
188-byte TS packet boundaries (`TimeshiftProxy.kt:234-237`), their duration is
estimated from average throughput, not transport timestamps
(`TimeshiftProxy.kt:155-175`), and the ring's target duration adapts to the
longest published chunk (`TimeshiftRing.kt:80-95`). Media3 always opens the
loopback playlist while the proxy is active (`IptvPlayer.kt:798-813`,
`PlaybackLadder.kt:43-51`), so the ladder's alternative URLs are inert, and
Cast copies the loopback media item (`IptvPlayer.kt:251-257`). Floating windows
create players with timeshift enabled (`PlayerViewModel.kt:431`,
`IptvPlayerFactory.kt:33-42`) while multiview opts out
(`MultiviewViewModel.kt:322`); both main and floating players therefore clear
the same `cacheDir/timeshift` directory (`TimeshiftProxy.kt:69-73`,
`SegmentStore.kt:60-66`), and one session's `start()`/`stop()` deletes the
other's segments.

**Rebuild.** Keep the loopback-proxy mechanism — it is the only design that
gives a seekable window without a second provider connection — and rebuild its
ownership and framing:

- `TimeshiftSession` is created per player session with a unique id and its own
  cache directory (`cacheDir/timeshift/<sessionId>`), deleted off the main
  thread on close. No two players can clear each other.
- Cut on **random-access boundaries**: locate PAT/PMT and an IDR (H.264) /
  IRAP (HEVC) sample before cutting, and derive `EXTINF` from PTS deltas
  (Media3's `TsExtractor` can report sample timestamps and keyframe flags
  without decoding). Byte alignment alone starts segments mid-frame: playback
  usually recovers, but a seek to that segment shows artifacts until the next
  keyframe, and the playlist's durations drift with bitrate changes.
- Make the proxy a **source factory**, not a hidden URL: it reports `Connecting
  / Live / Ended / Failed` (the state machine already exists,
  `LiveWindow.kt`). If it fails before the first segment, the player opens the
  direct upstream and marks the stream non-seekable; the ladder then tries the
  real alternatives. If it is live, only a proxy restart (current
  `reconnectLive`) re-opens the upstream — which is the correct single-connection
  behavior.
- Cast uses the original upstream URL, never `127.0.0.1`; the session knows both.
- Eviction is part of the session ring, not a coroutine per published segment
  with a 10 s sleep (`TimeshiftProxy.kt:185-203`); a single eviction pass per
  publish and a store keyed by session id.

**Tradeoffs.** The proxy inherently adds latency: at least `MIN_SEGMENTS = 3`
segments plus the player's live target offset, and it copies bytes through the
local server (CPU, battery, disk/RAM budget). Native catch-up (when the provider
offers archive) is lower-latency and cheaper; the right design uses catch-up for
archive and the proxy only for "DVR on a live-only provider". Accurate
keyframe-aligned segments are more code and an MPEG-TS demux dependency, but
they make seeking correct and `EXTINF` truthful. Per-session directories cost
cleanup work and a few MB of cache, and a killed process can leave an orphan
directory that startup must reap.

**Migration cost.** High. All 7 files under `core/player/timeshift` change,
plus `IptvPlayer.startTimeshift`/casting and tests; roughly 600–900 LOC.
No schema change. Verification needs a device: the current suite only tests the
pure ring/state machine and has no assertion-based proxy test (`M1` §4.4 test
gaps; `ProxyStartupMetricsTest` prints timings). A macrobenchmark or an
instrumented playback harness is a prerequisite for a credible before/after
claim, which this repository does not have today.

**Verdict: keep the mechanism, rebuild the session and framing; do it last.**
The payoff is correctness (seek, cast, shared-dir races) more than speed, and it
cannot be proven in the current JVM test harness.

### 4.5 Playback state and UI architecture

**Current.** `PlayerScreen` is a 2,420-line composable that collects **28**
state flows at the root (`PlayerScreen.kt:205-252`). `PlayerViewModel` is 992
lines with 20+ `MutableStateFlow`s, two mutexes and player lifecycle ownership
(`PlayerViewModel.kt:72-234`). `PlayerState` mixes transport status, track
lists, video stats, decoder name, dropped frames and frame rate
(`PlayerState.kt:39-77`); the frame-rate listener rewrites the whole state once
per second (`IptvPlayer.kt:332-351`), and the position poll updates every 500 ms
(`PlayerViewModel.kt:937-948`). Because `position` and `bufferedPosition` are
root-collected, every tick recomposes the whole screen, including
`AndroidView.update`, which reassigns `view.player`, `resizeMode` and the
subtitle style on every recomposition (`PlayerScreen.kt:514-560`).

**Rebuild.** Split state by update rate and make the player screen a thin
presenter over one session:

- `TransportState` (status, isLive, seekable, error) — changes on real events.
- `MediaStats` (frame rate, dropped frames, decoder, resolution) — 1 Hz,
  collected only by the info panel.
- `TrackState` (audio/subtitle choices) — changes on track events.
- Position/buffered position become a **leaf** state read only by the scrubber
  (e.g. `produceState` inside `TimeshiftBar`) instead of a root collection.
- `AndroidView.update` sets the player once via `remember(player)`; resize mode
  and subtitle style are separate, cheap updates; the player is not reassigned
  when only position changes.
- `PlayerUiState` is one immutable data class produced by the presenter, with
  `distinctUntilChanged`, so structural equality (not every emission) drives
  recomposition.

**Tradeoffs.** Splitting flows is mechanical but touches most of `PlayerScreen`'s
call sites; a wrong split can hide a needed recomposition (subtle UI bug). The
biggest structural win — moving player ownership out of the ViewModel — is the
same work as §4.6, so these two proposals should land together. Compose
performance cannot be measured in this repository today (no macrobenchmark
module), so the claim would be "fewer recompositions and fewer player
assignments" verified by code and unit tests, not a millisecond number, until a
device harness exists.

**Migration cost.** Medium–high. `PlayerScreen` and `PlayerViewModel` are the
two largest app files; expect 300–600 LOC moved or rewritten, plus 5–10 tests
around the presenter/zapping state. No persisted change, no public API change if
the presenter stays in `:app` and `IptvPlayer`/`StreamEngine` signatures are
preserved.

**Verdict: adopt as part of the playback-session work.** It is the difference
between "the player screen happens to be fast on this device" and "the player
screen only does work for the state that changed".

### 4.6 Playback ownership and navigation

**Current.** `PlaybackHandle` is a process-global `object` with mutable
`actions`, `playing`, `nowPlaying` and `positionMs` (`PlaybackHandle.kt:17-41`).
`PlayerViewModel.init` installs its closures and `releaseHandle()` clears them
(`PlayerViewModel.kt:102-117`, `:747-752`); `PlaybackService`
(`PlaybackService.kt:47-95`), `RemoteControlManager`
(`RemoteControlManager.kt:68-99`) and `RemoteViewModel` read the same globals.
There is no owner token: two live player entries overwrite and then clear each
other's actions, and a stale `onCleared` can blank a newer session. The
`AppShell` has two `AppNavHost` call sites, one per layout branch
(`AppShell.kt:97-140`), so switching between dock and phone layout (rotation,
foldable, multi-window) destroys the NavHost and its back stack. Because the
player is nav-entry-scoped, pushing the fullscreen player keeps the Multiview
entry (and its up to 9 players) alive on the back stack
(`AppNavHost.kt:62-70`; M1 §4.1).

**Rebuild.** An app-scoped `PlaybackSessionController`:

- owns the single active `IptvPlayer` + MediaSession + timeshift session;
- exposes `StateFlow` transport/media state and a typed command API validated on
  the main thread;
- is started/stopped by explicit user actions, not by a ViewModel's `init`;
- survives navigation, so a player screen is a **view** of the session, not its
  owner;
- publishes `NowPlaying` and position through the session's identity, never
  through a writable global.

Navigation:

- one `NavHost`, hoisted outside the layout branch; the dock/phone decision only
  chooses the chrome around it (`Scaffold`/`Box`), so the back stack survives a
  width-class change;
- Multiview "fullscreen" **hands the tapped tile's session** to the player route
  instead of pushing a second owner and keeping nine players alive; the other
  tiles pause or release under an explicit decoder/memory budget;
- PiP, Cast and the foreground service all talk to the same session, which also
  fixes the Cast loopback URL and the "two players publish one handle" class of
  bugs by construction.

**Tradeoffs.** This is the largest refactor in the proposal: it moves lifecycle
from ViewModel to a long-lived controller, so every screen that currently calls
`viewModel.player` changes, and background audio/PiP/Cast/remote must be
re-verified. It also changes `PlaybackHandle`, which is a de-facto internal API
for the service and remote — approval needed even though it is app-module only.
The benefit is not cosmetic: it removes last-writer-wins, makes player survival
intentional, and makes the back stack and the decoder budget independent.

**Migration cost.** High. New controller/session (~500–800 LOC), `PlayerViewModel`
reduced to a presenter, service/remote/PiP rewiring, `AppShell`/`AppNavHost`
changes, 10–15 tests (ownership, service intents, zapping, back-stack behavior).
No persisted change. Manual verification on phone + TV is mandatory.

**Verdict: adopt, in two steps.** Step 1 (low risk): hoist the single `NavHost`
and add an owner token to the global handle (a session id checked before
clearing) — this fixes the navigation and clobbering bugs without the full
refactor. Step 2 (approval): move ownership into the app-scoped session
controller and make Multiview hand off its active tile. Do not attempt step 2 in
the same change as §4.5.

## 5. Cross-cutting constraints the rebuild must respect

- **SQLite floor.** `minSdk = 26`; the framework SQLite on Android 8.0 is
  3.18.x. Do not design around `UPSERT` (3.24), `UPDATE ... FROM` (3.33) or
  window functions unless the app bundles `androidx.sqlite` — which changes the
  driver, APK size and migration risk for every existing database. The diff/
  staging SQL must be expressible in 3.18.
- **WAL.** Room uses WAL; cross-database transactions are not atomic. Staging
  belongs in the same database (temp or persistent table), not a second file.
- **Backups.** `BackupManager` and the backup JSON are a persisted format. Any
  generation pointer must define whether it is exported; a restore must not
  resurrect a generation that no longer exists.
- **Tests first.** M1 records no direct tests for `PlaylistImporter`,
  `EpgImporter`, `CatalogDao`, `EpgDao`, `PlayerViewModel` zapping or
  `PlaybackHandle`. Characterization tests are the gate before each phase, not
  an afterthought.
- **No device harness.** There is no macrobenchmark module and no
  assertion-based proxy test, so Compose/timeshift gains cannot be *measured*
  in this repository yet. Proposals that depend on device behavior are marked
  "verify on device" and must not be reported as measured wins here.

## 6. Migration plan, gates and cost

Each phase is independently revertible, keeps the public surface and persisted
format stable unless stated, and ends with green tests plus a measured number.

| Phase | Scope | Schema | Effort | Risk | Gate |
|-------|-------|--------|--------|------|------|
| 0 | Characterization tests: importer, EPG, PlaybackHandle ownership, zapping; new import benchmark | none | 1–2 files tests + benchmark | low | tests pin current behavior; no production change |
| 1 | Import network/parse off the write transaction; staged apply | none (temp table) | 3 files, ~500–700 LOC | medium | apply not >5% slower; writer lock no longer spans network; cancellation leaves catalogue intact |
| 2 | Narrow diff writes (provider columns only) | none | 1–2 files, ~100 LOC | low | one-channel-at-top fixture updates O(1), not O(n) |
| 3 | EPG Level A (channel-scoped activation, channel writer, prune in transaction) | none | 2 files, ~250 LOC | medium | previous guide readable on cancellation; import median not worse |
| 4 | Playback session + single NavHost + owner token | none | app-wide, ~800–1,300 LOC | high | background audio, remote, Cast, PiP, back stack on phone + TV |
| 5 | Timeshift session isolation + keyframe-aligned segments + ladder/cast fix | none | 7 files, ~700 LOC | high | device: seek, zap, cast, two concurrent players |
| 6 (optional) | EPG generation pointer + staging index; stable provider order | v29 | 2 migrations + DAO/query changes | high | operator approval; disk/read benchmarks |

Recommended order: **0 → 1 → 2 → 3 → 4 → 5**, with 6 only if the operator
accepts a schema change. Phase 1 and 2 are the best value: they remove the
biggest structural defects without touching formats or public APIs. Phase 4 is
the biggest correctness win but needs the most verification. Phase 5 is the
riskiest per unit of benefit and should wait for a device harness.

## 7. Alternatives considered and rejected

- **Full rewrite in a new module/framework.** Rejected: the stack is correct;
  the defects are ownership boundaries. A rewrite would discard 515 green tests
  and the migration history for no measured gain.
- **Drop the loopback proxy and play upstream directly.** Rejected: it loses the
  DVR window on live-only providers and re-opens a second connection on panels
  that refuse one. Catch-up URLs already cover provider-side archive.
- **Move staging to a separate SQLite file and swap by rename.** Rejected: WAL
  cannot commit across attached databases atomically, and backups couple the
  guide to the main DB.
- **Bundle `androidx.sqlite` to get UPSERT/`UPDATE FROM`.** Rejected for now:
  new driver, APK size and migration surface for a convenience the pipeline does
  not require.
- **Move imports into WorkManager only.** Rejected: workers already exist; the
  problem is what runs inside the transaction, not who schedules it.
- **Compose Multiplatform / KMP player core.** Rejected: no product requirement,
  large risk, no measured benefit.

## 8. Recommendation

1. **Approve Phases 0–3** (tests, import pipeline, narrow diffs, EPG Level A).
   They are format-neutral, public-API-neutral, and they address the measured
   structural costs: a writer lock held across network, full-catalogue copies,
   mass updates on an ordinal shift, and whole-window guide copies.
2. **Approve Phase 4 as a separate, larger decision** (playback session, single
   NavHost, owner token). It fixes the global-handle and back-stack classes of
   bugs; it is the highest-risk item that is still pure runtime code.
3. **Defer Phase 5** (timeshift rebuild) until a device/instrumented harness
   exists, and **Phase 6** (schema v29: generation pointer, staging index,
   stable order) until the operator explicitly accepts a persisted-format
   change.
4. **Do not do a big-bang rewrite.** The M6 measurements (quality paging 3.07×,
   quality estimate 17.1×, XMLTV 17.6%) came from incremental, test-pinned work;
   the rebuild proposals are worth doing because they remove structural defects,
   not because a rewrite is intrinsically faster.

## 9. What this proposal does not do

- It does not change any code, schema, migration, backup format, playlist/EPG
  format, public API or security code.
- It does not claim any future speedup. Every acceptance gate above names the
  benchmark and the threshold; the numbers will be measured in this session's
  harness only after the operator approves a phase.
- It does not cover the remaining deep-optimize milestones (polish, report);
  they follow after this proposal is reviewed.

### Verification for this milestone

This milestone is a document. The only executable gate is that the tree is still
green with no source change:

```bash
./gradlew testDebugUnitTest --offline
```
