# Core optimization pass

Objective: raise `:core` to a top-tier standard — bugs pinned by tests, less code,
measured performance, and a design proposal where the current one is the problem.
Branch: `feat/ui-redesign` (same line of work). Test runner: JUnit4 over the JVM.
Benchmark: `./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' -i`.

## Specs

- S1. Every logic bug fixed here has a test that failed before the fix.
- S2. Deletions are limited to declarations with no caller, verified by grep.
- S3. No performance claim without a before/after measurement in the same JVM.
- S4. No dependency upgrade mixed into this pass (deps were already at the ceiling).
- S5. Architecture changes are proposal-only until approved.

## Tasks

| ID | Milestone | Status | Commit |
|----|-----------|--------|--------|
| T1 | Map `core` (3 read-only explorers) | done | — |
| T2 | Baseline: suite + benchmark harness | done | `367cd70` |
| T3 | Deps: confirm latest stable, change nothing | done | — |
| T4 | Bugs batch 1 (recording, radio, catchup, ring) | done | `8c457c6` |
| T5 | Bugs batch 2 (proxy MIME, server window, Enigma2 UTF-8) | done | `82a04a6` |
| T6 | Simplify: dead code | done | `b27ed43` |
| T7 | Performance: segment cut | done | `4c6b8a3` |
| T8 | Rethink: proposal | done (proposal below) | — |
| T9 | Report | done | — |

## Log

### L1 (2026-12-11) "Use the deep-optimize skill" / scope: core module

Baseline recorded before any edit: 323 tests green, 14,522 main lines, 4,110 test lines,
199 files in the repo. No benchmark harness existed.

Three explorers mapped `data`, `player` and the rest plus the `:app` surface. The maps
produced ~60 findings; the ones fixed here are the ones a JVM test can actually pin.
The rest are listed under "Not done" with their evidence, not silently dropped.

### Measurements (median of 5, warmup 1, same JVM)

| Case | Before | After |
|------|--------|-------|
| cut 32 MB into 512 KB segments | 16.48 ms | **6.60 ms** |
| m3u 15k channels | 40.39 ms | unchanged (40–60 ms across runs; noisy machine) |
| xmltv 40k programmes | 56.42 ms | unchanged (57 ms) |
| ring 64 segments + 20 playlists | 3.87 ms | 4.81 ms (same code; run-to-run noise) |
| memory store 100 × 512 KB | 0.28 ms | 0.23 ms (same code) |

The parser numbers move ±50 % between runs on this machine, so they are recorded as a
baseline, not as a claim. Only the A/B inside one run is treated as evidence.

### L2 (2026-12-11) What was fixed, and why these

- `RecordingPlan.outcome` started a capture at its own end instant (zero-length file).
- `RecordingPlan.next` drifted an hour across DST (fixed milliseconds, not wall clock).
- `RadioDetector` let a "Radio" label win over an MP4, contradicting its own contract.
- `CatchupTemplate` emitted Arabic-Indic digits into URLs under ar/fa.
- `TimeshiftRing` let `EXT-X-TARGETDURATION` shrink when a long chunk was evicted.
- `IptvPlayer` told Media3 to read the loopback playlist as MPEG-TS on the first attempt.
- `TimeshiftServer` served a one-segment window the player cannot seek in.
- `Enigma2Parser` decoded percent escapes per `Char`, mangling every non-ASCII name.
- `TimeshiftProxy` lost the tail segment at EOF and reported the edge with a fixed bitrate.

### L3 (2026-12-11) Proposal: the import pipeline is the real problem (needs approval)

Nothing below is implemented. It is the answer to "with unlimited time, how would you
build it?", and it is where the user-visible cost actually lives.

1. **One transaction per import, not three.** Today LIVE is replaced, then MOVIE or SERIES
   can throw, leaving a half-updated catalogue with an error card. Stage each kind into a
   temp table and swap inside a single transaction, or keep the old rows until all three
   succeed.
2. **Diff instead of rewrite.** Every refresh pushes ~15k rows through `@Update` even when
   nothing changed: WAL bloat and a paging source invalidated for nothing. A content hash
   per row, compared in SQL, would cut the write set to the real delta.
3. **Stream the JSON.** `body.string()` → `JsonElement` → `List<Info>` → `List<Draft>` holds
   three or four copies of a 15k catalogue at once. `decodeToSequence` over the response
   stream, into batched inserts, holds one batch.
4. **The big API calls need the download client.** `get_live_streams` runs through the
   45-second client; on a TV box that is a single timeout away from a failed import. It
   belongs on `@DownloadClient` with retries.
5. **EPG: stage, then swap.** Cancelling a guide refresh currently deletes the *old* guide
   too (`deleteWindowForPlaylist`). Parse into a temp table, swap on success, keep the old
   window on any failure. Store validators for multi-source guides (today they are never
   stored, so the whole guide is re-downloaded forever).
6. **Timeshift as an explicit state machine.** LIVE / ENDED / FAILED, so the player gets an
   `ENDLIST` or a redirect instead of a frozen window when the upstream dies; segments
   aligned to 188-byte TS packets with a PAT/PMT at the start; range requests honoured;
   one generation of grace before a segment file is deleted under a client that just saw it
   in a playlist.
7. **Test the risky half.** `work/`, `PlaylistImporter`, `EpgImporter` and the timeshift
   proxy have no tests at all. A Robolectric or JVM-Room harness would let the import path
   be measured and pinned; today it is the least tested and most dangerous code in `core`.

Estimated effect: the import becomes interruptible without data loss, an unchanged refresh
writes ~0 rows instead of 15k, and peak memory during import drops from several catalogue
copies to one batch. None of it is provable with the current harness, which is why it is a
proposal and not a commit.

### L4 (2026-12-11) "Aplica la propuesta pero no pruebes nada en shield ahora mismo"

Applied, in two slices, verified by the JVM suite + build + lint (no device run, by
instruction):

1. **One transaction per import** — `refresh()` wraps the whole playlist import, so a
   failure in MOVIE or SERIES no longer leaves LIVE already replaced. (`c7408e5`)
2. **Diff instead of rewrite** — `planWrites()` returns only the real insert/update/delete
   set; an unchanged catalogue writes nothing. Pure, five tests. (`c7408e5`)
3. **Empty answer guard** — a kind that used to be full and comes back empty is a failure,
   not a deletion; the transaction keeps the stored rows. (`c7408e5`)
4. **Big calls on the download client** — `streams()` uses `@DownloadClient`; auth and the
   small calls keep the 45-second fail-fast client. (`ed7b85d`)
5. **EPG conditional GET restored** — the stored validator goes to the primary source even
   when there are extras, so the big guide is skippable again. (`ed7b85d`)

Deferred, with the reason:

- **Stream the JSON** (item 3): rewriting the parse path of a 15k catalogue without a
  measurement harness is risk without proof. Needs the Room/Robolectric harness first.
- **EPG stage-then-swap** (item 5): keeping the old guide on a failed sync needs a temp
  table (raw SQL) or a generation column (migration). Both are schema-level changes and
  cannot be verified here.
- **Timeshift state machine, packet alignment, range requests, eviction grace** (item 6):
  it changes what the player sees. The user asked not to touch the Shield, so it cannot be
  verified, and shipping it blind is exactly what the skill forbids.
- **Robolectric / JVM-Room harness** (item 7): replaced for now by pure functions and ports
  (`planWrites`, `SegmentCutter`, `playbackSource`) that are testable without Android.

### L5 (2026-12-12) The pending list, worked through

Completed, each with its test or its build evidence:

| Item | What was done | Commit |
|------|---------------|--------|
| Release | `:app:assembleRelease` green (R8, 5.8 MB) | — |
| Records: EOF | A stream that dies is `INTERRUPTED`, not `COMPLETED` (`reachedWindowEnd`) | `c06e197` |
| Records: rename | A failed rename no longer reports a path that does not exist | `c06e197` |
| Records: stop | `stop()` clears the cancelled call instead of keeping it | `c06e197` |
| Sync period | `refreshPeriodHours()` clamps 1..168 before WorkManager sees it | `18a6056` |
| Archive | A flag without a duration is no archive (`catchupDaysOf`) | `18a6056` |
| Backup | 17 missing settings added, mapped both ways, coverage test by reflection | `86e9938` |
| Logo pack | Stage, validate, swap: a bad ZIP no longer wipes the current logos | `3ed53e6` |
| Xtream time | Guide strings read in the panel's zone, cached from the login answer | `4417a50` |
| Theme | `ColorScheme`/`ExtraColors` remembered by (dark, accents) | `276a557` |
| Catalogue | `ArtworkQueue`: page N no longer re-queries N pages; bounded set | `276a557` |
| Panel numbers | One `panelInt`/`panelLong`; the OTC parser no longer drops `"3.0"` | `d1f9a81` |
| Zip | Ignored in `.gitignore` | `987d195` |
| Branch | `feat/ui-redesign` pushed to origin | — |
| Segment cut | Aligned to 188-byte TS packets | `780d4d2` |
| Eviction grace | A segment survives one reload before it is deleted (404 -> fatal error) | `cdb6abe` |

Still open, and why:

- **EPG stage-then-swap**: needs a `generation` column (a Room migration that
  touches every guide query) or a temp table over raw SQL. Either one can make
  the guide disappear for every user if a predicate is wrong, and this machine
  cannot run the Room path. It stays out until a Robolectric harness or a device
  is available.
- **Streaming JSON in the import**: a rewrite of the parse path for a 15k
  catalogue. The gain is memory, which cannot be measured here, and a parsing
  regression would break every playlist.
- **Timeshift state machine, range requests, eviction grace**: they change what
  the player sees and need the device.
- **Robolectric/JVM-Room harness**: adding the dependency and wiring the
  importer's collaborators is its own change; it is the enabler for the two
  items above.
- **Pull request**: the branch is pushed; opening one PR for the whole redesign
  contradicts the repo's chained-PR strategy, so the slice boundaries are the
  user's call.

### L6 (2026-12-12) The harness, and the guide swap it unlocked

**Harness.** Robolectric 4.18.1 + merged resources + the exported schemas as test
assets: `:core` now opens a real Room database in memory on the JVM. The first test
wrote a programme without its playlist and the database refused it with a foreign-key
error — the harness was working before the feature was written.

**EPG swap (parabola 7).** `epg_programs` is no longer cleared before the parse. New
rows land in `epg_staging` and are swapped in one transaction when the sync finishes:

- the old guide stays readable during the sync because no read query knows the table;
- a cancelled or failed sync deletes only the staged rows;
- a zero-programme answer never swaps, so a bad guide cannot erase a good one;
- `epg_staging` is a declared entity (Room only creates/validates declared entities, so
  a fresh install would otherwise lack it);
- database v27 with `MIGRATION_26_27`, validated by `MigrationTestHelper` against the
  exported v26 and v27 schemas.

Evidence: `EpgStagingTest` (failed sync keeps the old rows, a finished sync replaces the
window and keeps the history before it, an empty set swaps nothing),
`EpgStagingMigrationTest` (v26 → v27 builds and validates), 393 core tests green, lint
"No issues found".

**P17 leftovers, checked one by one.** Two of the three "duplications" did not exist:

- `programsInWindow` and `allProgramsInWindow` differ by `xmltvChannelId`; both are
  called (the guide inspector and the repository). Not merged.
- `XtreamUrls.decode` is a *query-string* decoder (`URLDecoder`, `+` is a space), which
  is correct there; Enigma2's is a path/host percent decoder. Different jobs.
- `M3uParser.readAll` was real: a test-only helper in production. Removed; the benchmark
  collects the entries itself.

**Still open:** streaming JSON in the import (memory win unmeasurable here, parsing
regression risk), the rest of the timeshift state machine (changes what the player sees;
needs the device), and more `:app` tests (the module has 24; the risky code is in
`:core` and now has the harness).

### L7 (2026-12-12) P6 and the rest of the range story

**P6, streaming catalogue.** `get_live_streams` reads tens of megabytes. The client did
`body.string()` → `parseToJsonElement` → list: three copies of the catalogue alive at
once. Now `withBody` hands the response stream to
`Json.decodeToSequence<JsonObject>`, so only the row list is materialised. The defensive
`JsonObject` accessors are unchanged.

A trap: the streaming decoder reads a lone object as one element, which would turn the
panel's error answer into an empty catalogue and make the importer delete every stored
stream. The first significant byte is checked (BOM and whitespace skipped) and pushed
back; a non-array answer throws.

Tests: one row of a 20,000-row catalogue read through a stream that throws past its first
64 KB (lazy, not buffered); 15,000 rows end to end with mixed types; 15,000 rows over
MockWebServer; an error object as a failure.

**P8, Range requests.** The loopback server read and discarded the request headers and
always answered from byte 0. Headers are read now: `Range: bytes=N-` → 206 with
`Content-Range`, start past the end → 416, plain request → 200 with `Accept-Ranges`.
Suffix ranges are ignored rather than guessed. Tested over sockets and at the header.

**KSP flake.** Three normal builds died in `:app:kspDebugKotlin` with "Number of loaded
files in snapshots differs" and passed on retry. `ksp.incremental=false` trades seconds
for a build that is either green or red for a reason.

### L8 (2026-12-12) The app module gets the harness, and the release runs under R8

**P16, first slice.** Robolectric and merged resources are configured for `:app`. The
first characterisation test pins the phone handoff bitmap (`qrBitmap` made internal):
square at the asked size, white quiet zone at the corners, dark modules in between, and a
size too small to scan clamped to 64 px. The app suite goes from 24 to 27 tests, all on
the JVM.

**P0, the release under R8.** `com.iptvplayer` 0.6.1 was rebuilt with every fix of this
session, installed over the previous one (same sideload key, data kept) and opened: Live
TV renders 15,296 channels, the guide screen works, no crash. That also exercises the
v27 database on real data — the app cannot render the catalogue without opening it, and
Room throws on a failed migration.

Still waiting for a provider failure: the error overlay and the bounded reconnection are
tested in the JVM but have not been observed on the device.

### L9 (2026-12-12) The timeshift state machine, and why the device check needs a hand

**State machine.** `upstreamFailed: Boolean` could not tell a stream the provider closed
from one it never opened, so server and player treated both the same. `LiveWindowMachine`
now has Connecting, Live, Ended, Failed and Stopped: Ended/Failed are terminal (a late
exception after a clean EOF cannot rewrite it), a stopped session ignores late callbacks,
the server serves ENDLIST when the window is closed and the 302 to the provider only when
the upstream failed. Five machine tests plus the server's two outcomes (ENDLIST, 302). 407
core tests green.

**Why P0 is still blocked.** The Shield reaches the provider over `eth0` (192.168.1.13),
which is the same interface adb uses. `svc wifi disable` does not cut the provider (Wi-Fi
is not the route), and bringing `eth0` down would cut adb with no way to bring it back.
Forcing the refusal needs either the Ethernet cable out for a minute, or permission to
open the account's remaining concurrent connections from the host to make the panel
refuse the app — the first is a manual step, the second spends the user's credentials.

### L10 (2026-12-12) P0 observed on the Shield

Forcing a provider failure without touching the cable: the box reaches the provider over
`eth0`, the same interface adb uses, so Wi-Fi off would not cut it and `eth0` down would
cut adb too. Instead, `settings put global http_proxy 127.0.0.1:1` — OkHttp's default
proxy selector honours it, the loopback window stops growing, and the setting is one
command away from being cleared.

Observed, in order:

1. Picture froze with the buffering spinner while the loopback playlist stopped growing.
2. `ExoPlaybackException: Source error` at 12:38:50, 12:39:03, 12:39:06, 12:39:11,
   12:39:18, 12:39:29, 12:39:43, 12:39:56 — the backoff ladder, bounded, not a loop.
3. The overlay: **"Playback failed — The stream could not be reached. Check the connection
   or the provider."** with Retry / Try another source / Back.
4. `settings put global http_proxy :0`, Retry, and the channel came back: new decoder line
   in the log and a live frame (95:17, RAC 1-2 DEP).

The proxy setting is cleared (`:0`). P0's two items are now seen on the device: the error
overlay and the bounded reconnection. The buffering watchdog path (20 s stuck → reconnect)
was not the one that fired here: the failure arrived as a source error, which the reconnect
policy owns; both end in the same overlay.

### L11 (2026-12-12) P16: the app module has tests for its bridges

The app suite went from 24 to 34, in three merged slices (#7, #8), all on the JVM:

- **QR handoff** (`QrImage`): square at the asked size, white quiet zone, dark
  modules, a size too small to scan clamped.
- **Reminder notification** (`reminderNotification`): channel, title, the "Watch" action
  only when the reminder knows its channel, deep link `iptvplayer://play/42`; without a
  channel it opens the shell and offers no action.
- **Background playback** (`PlaybackService`): transport intents reach the player, toggle
  decides pause/play from the current state, a title intent goes foreground with a media
  notification. The intent contract became `internal` so the test drives the real entry.
- **LAN transfer** (`LanSyncClient.fetch`): the payload arrives whole; a 404 is an error,
  not an empty backup that would wipe data.

Where the boundary is, honestly: `ChannelEditorServer` needs four repositories and a LAN
socket, and the screens need a Compose UI harness (`ui-test-junit4` + Robolectric). Both
are their own slices, not a missing test in this one. `TvHomePublisher` writes to the
system TV provider, which Robolectric does not provide.

### L12 (2026-12-12) The audit bugs

Fixed in #9, after v0.7.1 (so a 0.7.2 would carry them):

- **`TimeshiftProxy.written`** was a plain HashSet shared between the copy thread and the
  caller — the same CME that killed the app through the ring, one object over. It is a
  synchronized `SegmentLedger` now, with a six-thread test that captures any throwable.
- **`ensureArtwork`** contains a failing resolver per item instead of aborting the rest.
- **`GeneratedLogo`** compiles its three regexes once; **`minTouchTarget`** lost a
  `composed` wrapper that held no state.
- **Restore** clears watch history: it is not in the backup and pointed at the profiles
  that just disappeared.

Checked and left, with the reason:

- `RecordingManager.start()` returns the file before the first byte, but **nothing in the
  app calls it**; the early return has no observable effect today.
- `DlnaDiscovery` fetches device descriptions serially inside the SSDP loop; a parallel
  version needs a DLNA harness to be proven, not eyeballed.
- `PcmDelayLine` allocates the output buffer per callback; removing it changes the audio
  processor's API.
- Favourites' unique key omits `kind`: adding it is a migration that can fail on existing
  duplicate rows unless a dedupe runs first — its own slice.
- `M3uParser` parses `user-agent`/`referrer` and drops them: cleanup, not a bug.

### L13 (2026-12-12) The five reviewed bugs

All in #10, each with the harness it needed:

- **Favourites** are unique per `(playlistId, uid, kind)` (database v28,
  `MIGRATION_27_28`). The new key only adds a column, so no existing row can violate it;
  `MigrationTestHelper` validates the schema and a second test proves both kinds persist.
- **Recording start** is `suspend`/`File?` with a 15 s first-byte handshake. The caller was
  real after all: `_stream.value?.let(recording::start)` in `PlayerViewModel`, a method
  reference the earlier grep missed. The player now starts it from a coroutine and a refused
  stream leaves the flag off. Tested with MockWebServer (a body becomes a published file; a
  500 returns null).
- **DLNA** fetches device descriptions on a 4-thread pool instead of inside the SSDP receive
  loop. `parseDevice` is internal and tested (relative control URL resolved, non-AVTransport
  rejected).
- **PcmDelayLine** writes into a caller buffer and the audio processor reuses two scratch
  arrays. The offset test caught a bug in the first version: the silence while the ring
  fills was not written, so a reused buffer would have played the previous callback's bytes.
- **M3uParser** no longer carries `user-agent`/`referrer` into fields nothing read; the
  `#EXTVLCOPT` branch disappeared with them, since the generic `#` skip already covers it.

417 core + 34 app tests, lint clean.

### L14 (2026-12-12) The Compose harness

`ui-test-junit4` through the Compose BOM, `ui-test-manifest` on debug and Robolectric
NATIVE graphics: `:app` can now drive composables with real semantics on the JVM. Two
tests prove it on the pieces every screen is built from — `EmptyState` renders its copy,
`PillTab` shows its label and reports the click. The app suite is 36. The screens still
need their own tests; the plumbing no longer stands in the way.

### L15 (2026-12-12) The channel editor

The phone editor's HTTP contract is pinned with the real server: in-memory database, real
repositories, importer and clients. `GET api/channels` lists the live channels and their
total; `POST api/channel` hides, renames and stars one, and the database reflects all
three; a request without the token gets 404. On a machine without a LAN address the test
skips with an assumption rather than failing for the wrong reason. App suite: 38.
