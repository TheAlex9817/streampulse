# Responsive and modern UX for the television

Objective: a full visual and interaction audit of the app, the findings applied, and the result verified on the Shield.
Branch: `main` (work-unit commits, pushed after each).
Delivery strategy: work-unit commits straight to `main`, as every previous slice of this project.
Test runner: `./gradlew :app:assembleDebug :app:testDebugUnitTest` (Java 21 at `/home/linuxbrew/.linuxbrew/opt/openjdk@21`).

## Specs

- S1: "Ahora una verificacion completa con errores bugs y mejoras de ux ui" — the audit must cover every screen, not one.
- S2: "Quiero una app responsiva y moderna" — the layout must adapt to the size of the screen instead of branching on a single `isTv` flag.
- S3: "Lo que encuentres lo aplicas y verificas en la shield" — the findings are applied and proven on the real device, with screenshots.

## Audit

The screen dumps alone were not enough: the pixels were the point. Every screen of the running app was captured from the Shield at 3840x2160 and read.

| Screen | What the capture shows |
|---|---|
| Live TV | The category rail takes a third of the screen with text big enough to wrap over two lines. Six channels fit, the programme line is as loud as the channel name, the progress bar runs the whole width of the row and the star sits at the far end, alone. |
| Movies | The only screen that reads well. The hero and the posters work, but the title of the first row is cut by the bottom edge. |
| Series | The artwork does not load: the cards are black rectangles with a star floating in the corner, and the hero is an empty grey box. The titles are cut as well. |
| Guide | Broken. The channel column is a third of the screen and the names wrap over three lines, the programme blocks are clipped by that column, and the "now" block is a saturated blue slab that swallows the row. |
| Settings | A wall of blue headings over black, a text field 1 700 dp wide and a huge empty area. |
| Playlists | The content is pinned to the left edge while the button that adds one sits 1 600 dp away from it. |
| Navigation rail | Only the selected item shows a label, so the rail reads as an empty black column, and the selection is amber while the app accent is blue. |

## The plan

- S2 is answered with a width class instead of the `isTv` flag: compact, medium and expanded decide the navigation, the filters and the grid.
- The shared kit is written by the parent first, because three units consume it: the width class, the type scale, the navigation rail and the category rail.
- The screens are then written in parallel by three units over disjoint surfaces.

## Tasks

- T1 (S1, S3) Route: inline — capture and read every screen of the running app. Status: done.
- T2 (S2) Route: inline — the shared kit: the width class, the type scale, the navigation rail and the category rail. Status: done.
- T3 (S2, S3) Route: delegated — three units over disjoint surfaces: live TV and the guide, the catalogue, the settings and the playlists. Status: done.
- T4 (S3) Route: inline — build, tests, install on the Shield, capture every screen again and compare. Status: done.

## Log

- L1 (2026-10-19): "Ahora una verificacion completa con errores bugs y mejoras de ux ui / Quiero una app responsiva y moderna / Lo que encuentres lo aplicas y verificas en la shield"
- L2 (2026-10-19): The screen dumps could not be judged: they carry no colour, no type size and no balance. The captures could be read, so the audit is visual.
- L3 (2026-10-19): The captures show the app is functionally complete but visually unfinished: the type is oversized for the space, the category rail is a third of the width, the guide is broken and the settings screen has no layout at all.
- L4 (2026-10-19): The seam check found the Coil 2 signature of `onError` (one parameter) written as the Coil 3 one. The parent fixed the three call sites.
- L5 (2026-10-19): The captures found a regression the units introduced: the row buttons of the live TV list stopped drawing. A `widthIn` cap and a `weight` on the same row let the content overlap the buttons and pushed them off the screen. The content is now weighted only when the width is not expanded.
- L6 (2026-10-19): The screen is 960 dp wide, not 1920: the captures are 3840 px at a density of two. Every cap of 880 dp was therefore the full width of the content area and never bit. The settings form is 640 dp and the playlist card 720 dp, and both are centred.
- L7 (2026-10-19): Three work-unit commits, each one compiling on its own: the kit, the television layout and the forms. The unit tests went from 57 to 59, with no failures and no warnings.
- L8 (2026-10-19): Verified on the Shield: the favourite toggles from the list, the player opens with the focus on play/pause, the zapping changes the channel, the series show a placeholder instead of a black rectangle, and no screen crashes.
- L10 (2026-10-19): The viewer reported that the carousel threw the text out of its space instead of rotating inside it, that the app took long to start, and that the Shield was in use. The first version of the marquee measured the text without a limit and translated it, with no reliable clip: the text spilled over the row. It now moves inside a horizontal scroll, which clips to its own viewport.
- L11 (2026-10-19): The startup was measured on the captured logcat: the process needed 2.9 seconds to draw its first frame, and the WorkManager initialisation (it walks the job scheduler of the system) landed right on it. The work that needs WorkManager now starts after the first frame. The queries of the first screen were measured against the real database and they are all fast (5-60 ms), so the database was never the problem.
- L12 (2026-10-19): The release build had never compiled: the logging interceptor was a debug-only dependency and the network module imports it in every variant. With that fixed and the keep rules completed, the release APK is 4.2 MB against 27.4 MB of the debug one, and the dex that the television has to verify at startup is six times smaller.
- L13 (2026-10-19): The viewer found the player overlay incoherent: the controls were round and the overlay was a square, so it looked unfinished. The controls now live in a translucent rounded pill, the information card and the seek bar keep the same measure and sit centred, and the two panels share one veil and one edge so they read as the same family.
- L14 (2026-10-19): The Shield was in use, so the change was checked with a mock drawn from the exact dp numbers of the code instead of on the device: the pill measures 476 dp of a 960 dp screen and the buttons fit inside it.
- L15 (2026-10-19): The viewer asked how to make a stream with few frames per second look fluid, and noticed the frame rate was missing from the stream info. The research: the player cannot invent frames (Media3 has no interpolation), the judder of a 25 fps stream on a 50 Hz television is decided by the television, and Media3 only tells the surface the frame rate the container declares, which an MPEG-TS stream does not. So the app now measures the real frame rate with the frame metadata listener, tells the surface that rate, and shows the frame rate and the refresh of the display in the info panel.
- L16 (2026-10-19): The viewer asked for the option that other players have: match the frame rate of the television. The mechanism is the surface telling the display how many frames per second the content has, and the display answering with an output that is a multiple of it: a 25 fps stream makes the television change its output to 50 Hz instead of repeating every frame twice and a half at 60 Hz. It is a setting now, in the playback section, and it is on by default.
- L18 (2026-10-25): The viewer asked for the option that lets a panel with a certificate nobody signed work. Half the panels serve a self-signed, expired or misconfigured certificate, and without it the app cannot talk to them at all. It is a switch in the network section and it is off by default, because the certificate is the only thing between the viewer and somebody in the middle reading the credentials of the panel. The trust manager is installed once and reads the flag on every handshake, so one client serves both modes and the setting takes effect without rebuilding anything; the playback client derives from the same one, so an HTTPS stream behind a broken certificate plays too. A refused handshake now says which setting fixes it instead of leaving a raw exception on the playlist card. It is proven against a real handshake: a local server with a self-signed certificate, which the strict policy refuses and the trusting one lets through.
- L19 (2026-10-25): The same refused handshake was drowning in the player as "the stream could not be reached", so the sentence now names the certificate and the setting when the cause of the playback error is one, and only while the switch is off. Both new settings travel in the backup file, with a default so a file written by the previous build still restores, which is proven by decoding the old shape in a test.
- L17 (2026-10-19): Engram mirror pending: the Engram server rejects writes with "could not resolve an authoritative OpenCode runtime session". This document stays the source of truth until it recovers.
