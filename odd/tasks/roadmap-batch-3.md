# Roadmap batch 3: account health, focus, capacity, parental, live edge

Branch: main · Runner: `./gradlew :core:testDebugUnitTest :app:testDebugUnitTest`
Requested: "aplicar todos por fases con su deep optimize" (all seven findings of the delta report).

## Specs

- **S1 Account health.** The Xtream snapshot the importer already parses (`status`, `exp_date`, `max_connections`, `active_cons`, trial) is persisted per playlist (v24), shown on the playlist card, and turned into one sentence when playback fails. The account is re-asked on failure, throttled to once per 15 s. HTTP refusals (401/403/456/458/461/429) get their own explanation.
- **S2 Focus restoration.** Leaving the channel list and coming back lands on the channel that was focused: the list remembers index + id in the ViewModel and re-scrolls and re-focuses once the row is loaded.
- **S3 Multiview capacity.** Panes are capped by the smaller of the heap budget and the provider's declared connections (summed across playlists, v24 data). The screen says which ceiling cut the mosaic.
- **S4 Parental.** Categories can be locked (v25). Locked groups and their channels disappear from the list until the PIN is typed; the PIN is asked once per session. Settings can require the same PIN. A removed PIN un-hides everything instead of locking the user out.
- **S5 Sleep timer.** Already implemented in the player options; verified, no change.
- **S6 Focus trap.** While a picker or the info panel is open, the video surface behind it cannot take focus.
- **S7 Live edge.** A LIVE / "Go live" control appears on live channels when the buffer is behind the edge and seeks back to it.

## Tasks

| ID | Spec | Status |
|----|------|--------|
| T9 | S1 | done |
| T10 | S2 | done |
| T11 | S3 | done |
| T12 | S4 | done |
| T13 | S5 | already shipped |
| T14 | S6 | done |
| T15 | S7 | done |

## Log

L5 (user): "aplicar todos por fases con su deep optimize"

Discovery items dropped on inspection: the sleep timer already exists in the player options (`PlayerScreen.kt`, `sleepMinutes`), so S5 is a verification, not code.

## Deep-optimize notes

- **Correctness first:** every new rule has a pure test (`AccountHealthTest` 10 cases, `MultiviewCapacityTest` 3, plus HTTP hint in `PlayerErrorMessageTest`). 330 unit tests green.
- **Data already there:** the Xtream account was parsed and thrown away (`XtreamClient.kt:59-62`); the work was persisting and surfacing it, not new networking.
- **Privacy default:** the "has PIN" flag starts true so a locked group is never rendered for a frame before the settings read.
- **No focusRestorer:** Compose 1.7.6 (BOM 2024.12.01) predates `Modifier.focusRestorer`, so restoration is explicit (index + id in the ViewModel). Upgrading the BOM mid-batch would risk every screen for one modifier.

## Verification (as far as the hardware allowed)

- `./gradlew :core:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug` → **BUILD SUCCESSFUL**, **330 tests** (306 core + 24 app), no warnings.
- Migrations v24/v25 applied with `sqlite3` over a real copy of the device database at v23: the six account columns and `categories.locked` land with the expected types (`accountTrial` and `locked` are `INTEGER NOT NULL DEFAULT 0`). Room's own identity check still needs the device.
- Not verified on device: the Shield dropped off ADB (`connection refused`; the host still pings it), so the account card, focus restoration, parental gate, provider pane cap, LIVE button and overlay focus trap were not exercised on hardware in this batch.

## Blocked

- The Shield is on the network but not accepting ADB (`192.168.1.11:5555`, connection refused). Waking it or re-enabling network debugging is a manual step.
