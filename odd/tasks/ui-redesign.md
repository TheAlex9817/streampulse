# UI redesign: design system + 5 reference screens

Objective: apply the exported design system (tokens, type scale, pill shell, tonal
surfaces) to the presentation layer only. Playback, EPG maths, Xtream/M3U parsing,
data models and networking stay untouched.
Branch: `feat/ui-redesign`. Delivery: `ask-on-risk`. Runner: `./gradlew :app:assembleDebug`
plus `./gradlew :core:testDebugUnitTest :app:testDebugUnitTest`.

## Specs

- **S1 Tokens and theme.** "Migra el tema global de la app a los colores, tipografías,
  radios y espaciados definidos en el sistema de diseño adjunto. Sustituye el fondo negro
  puro (#000000) y los botones azules planos por la escala de superficies oscuras
  tonales, el verde esmeralda para el foco activo/progreso y el ámbar para insignias en
  directo y audio activo."
  Tokens: primary `#4EDEA3`, on-primary `#003824`, primary-container `#10B981`,
  secondary `#FFB95F`, secondary-container `#EE9800`, error `#FFB4AB`,
  background/surface `#10141A`, surface-container-lowest `#0A0E14`, low `#181C22`,
  container `#1C2026`, high `#262A31`, highest `#31353C`, on-surface `#DFE2EB`,
  on-surface-variant `#BBCABF`, outline `#86948A`, outline-variant `#3C4A42`.
  Radii 6/10/12/16/24/full. Space 4/8/16/24/32/section 40/page 32.
  Fonts: Space Grotesk (display, headline), Instrument Sans (title, body, label),
  Space Mono (mono telemetry).
- **S2 Shared shell.** "Implementa la barra superior flotante en píldora (Live TV, Guía,
  Películas, Series, Buscar + acciones rápidas de Multiview, Listas y Ajustes) de forma
  consistente en todas las pantallas principales."
- **S3 Focus and touch.** "Asegúrate de que todas las tarjetas de canal, bloques de la
  guía, chips de categoría y botones mantengan un anillo de foco bien visible para
  navegación con mando (D-pad) y un área táctil mínima cómoda." Minimum touch target:
  48dp height for interactive rows and chips.
- **S4a Live TV.** "Cabecera de canal destacado + chips horizontales + cuadrícula de
  canales en 2 columnas con número, progreso del programa y telemetría (1080p · Mbps)."
- **S4b Player.** "Controles divididos (cabecera con calidad del stream + barra inferior
  translúcida con información del programa, botón «Ir al directo» y dock de transporte)."
- **S4c Multiview.** "Selector de cuadrícula superior + rejilla con indicador de audio
  activo y acciones rápidas en la señal enfocada."
- **S4d Guide (EPG).** "Parrilla con barra de tiempo actual e inspector inferior de
  programa."
- **S4e Movies/VOD.** "catálogo VOD con héroe destacado y pósteres limpios."
- **S5 Untouched logic.** "No modifiques los modelos de datos, reproductor nativo,
  decodificación ni lógica de red; adapta únicamente la capa de presentación, estilos y
  componentes UI." No changes under `core/data`, `core/player` (engine), DAO, repository,
  parser, network, or any ViewModel contract.

## Tasks

| ID | Spec | Route | Status | Evidence |
| --- | --- | --- | --- | --- |
| T1 | S1 | inline | done | 5d08efe — theme/Color.kt, Theme.kt, Type.kt, AccentColors.kt, Dimens.kt, res/font |
| T2 | S1, S3 | inline | done | 5d08efe — modifier/Focus.kt, components/Primitives.kt |
| T3 | S2 | inline | done | 5d08efe — navigation/AppShell.kt, Destinations.kt |
| T4 | S4a | inline | done | 8c76d74 — feature/live/LiveTvScreen.kt, ChannelRow.kt |
| T5 | S4b | inline | done | 25ae04e — feature/player/PlayerScreen.kt |
| T6 | S4c | inline | done | 1683ecf — feature/multiview/MultiviewScreen.kt |
| T7 | S4d | inline | done | 4d47db9 — feature/guide/GuideScreen.kt |
| T8 | S4e | inline | done | 812ca12 — core/ui/catalog/CatalogGridScreen.kt, HeroBanner.kt, PosterCard.kt |
| T9 | S5 | inline | done | :core + :app unit tests green, :app:assembleDebug 32 MB |
| T10 | S2, S4 | inline | done | 2ae4fa1 — feature/search/SearchScreen.kt |
| T11 | S4 | inline | done | d9716a3 — feature/series/SeriesDetailScreen.kt |
| T12 | S4 | inline | done | 8beb0cb — feature/playlists/PlaylistsScreen.kt, AddPlaylistScreen.kt |
| T13 | S4 | inline | done | 180d9aa — feature/settings/SettingsScreen.kt |
| T14 | S1 | inline | done | 6d04c07 — drawable/ic_launcher_foreground.xml, drawable-nodpi/tv_banner.webp, values/colors.xml |
| T15 | S1 | inline | done | e353902 — app_name, TV home channel, media session |
| T16 | S3 | inline | done | 4c11f8a — device pass: shell width, focus escape, hero/grid sizing, empty-filter trap |

## Log

### L1 (2026-12-10) Original request

> Objetivo: Rediseñar la interfaz de nuestra app de IPTV aplicando el nuevo sistema de
> diseño y las pantallas de referencia exportadas, manteniendo intacta toda la lógica
> actual de reproducción, EPG, listas Xtream/M3U y navegación con mando (D-pad) / táctil.
>
> Archivos de referencia: Te adjunto el sistema de diseño y las 5 pantallas rediseñadas
> (Live TV, Reproductor, Multiview, Guía EPG y Películas/VOD).
>
> Instrucciones de implementación:
>
> Sistema de tokens y tema: Migra el tema global de la app a los colores, tipografías,
> radios y espaciados definidos en el sistema de diseño adjunto. Sustituye el fondo negro
> puro (#000000) y los botones azules planos por la escala de superficies oscuras
> tonales, el verde esmeralda para el foco activo/progreso y el ámbar para insignias en
> directo y audio activo.
> Navegación y shell común: Implementa la barra superior flotante en píldora (Live TV,
> Guía, Películas, Series, Buscar + acciones rápidas de Multiview, Listas y Ajustes) de
> forma consistente en todas las pantallas principales.
> Foco TV (10-foot UI) y táctil: Asegúrate de que todas las tarjetas de canal, bloques de
> la guía, chips de categoría y botones mantengan un anillo de foco bien visible para
> navegación con mando (D-pad) y un área táctil mínima cómoda.
> Pantallas prioritarias: Aplica primero la estructura y jerarquía visual de las
> pantallas de referencia en:
> Live TV: Cabecera de canal destacado + chips horizontales + cuadrícula de canales en 2
> columnas con número, progreso del programa y telemetría (1080p · Mbps).
> Reproductor: Controles divididos (cabecera con calidad del stream + barra inferior
> translúcida con información del programa, botón «Ir al directo» y dock de transporte).
> Multiview: Selector de cuadrícula superior + rejilla con indicador de audio activo y
> acciones rápidas en la señal enfocada.
> Guía (EPG) y Películas: Parrilla con barra de tiempo actual e inspector inferior de
> programa, y catálogo VOD con héroe destacado y pósteres limpios.
> Restricciones: No modifiques los modelos de datos, reproductor nativo, decodificación
> ni lógica de red; adapta únicamente la capa de presentación, estilos y componentes UI.
> Empieza proponiendo el plan de archivos a tocar y aplica los cambios pantalla por
> pantalla.

### L2 Source material

The five reference screens and the token block live in
`stitch_redise_o_moderno_iptv.zip` (extracted to `/tmp/opencode/stitch`). The theme
extension of `live_tv_y_canales_redise_o/code.html` is the single source of the tokens
copied into S1; the other pages repeat the same block.

### L3 Accent preference kept

The app already lets the viewer pick an accent (`AccentColor`). The design's emerald is
added as a new value and becomes the default for fresh installs; a stored preference still
wins, so nobody's chosen colour is silently replaced. `AccentColor` stays in the prefs
file untouched otherwise (adding an entry does not change a data model).

### L4 Verification evidence

- `./gradlew :core:compileDebugKotlin` and `:app:compileDebugKotlin`: no errors, no
  compiler warnings.
- `./gradlew :core:testDebugUnitTest :app:testDebugUnitTest`: BUILD SUCCESSFUL
  (includes AccentColorsTest, which pins one colour per accent and readable text).
- `./gradlew :app:assembleDebug`: BUILD SUCCESSFUL, 32 MB APK.
- Not verified on a device: the Shield (192.168.1.12) had the debug build in the
  foreground, so installing over it would have interrupted the viewer. The APK is
  ready at app/build/outputs/apk/debug/app-debug.apk.

### L5 Known constraints of the pass

- The design's spotlight uses a broadcast still; a channel has none, so the panel
  is a tonal gradient with the real logo on it.
- The per-channel bitrate only exists for channels the player has measured; the
  rest show the estimate from the name (`≈ 1080p`), never an invented Mbps.
- Series detail, playlists, settings and search inherit the new tokens but keep
  their old layouts: they were not in the five reference screens.

### L6 (2026-12-10) Second pass: every screen in the folder

L6.1 verbatim: "tienes tambien mas pantallas para adaptar en la carpeta, revisa que
hayas hecho todas" and "cambiaste los logos tambien? estan en la carpeta".

The archive holds nine screens, not five: Search, Series detail, Playlists +
Add playlist and Settings were still on the old language, plus the two logo
exports (16:9 TV banner, 1:1 icon). All of them are covered by T10-T14.

- Search keeps its four paging sources and gains a local result-group filter; the
  "remind me" button of the reference is not implemented because search does not
  own reminders.
- Series detail takes the 4/8 split on a television; the poster keeps 2:3 instead
  of the reference's 16:9, because provider series artwork is portrait.
- Playlists keeps its route-based add screen instead of the reference's single
  two-pane page: merging them would change navigation, not presentation.
- Settings keeps the accordion and adds the rail of the reference as an index that
  scrolls to the measured section.
- The 1:1 mark is a vector (crisp at every density, usable as the monochrome
  layer); the 16:9 banner is the exported artwork, which carries the "StreamPulse"
  wordmark while the app label is still "IPTV Player". That mismatch is a product
  decision left open, not an oversight.

### L7 (2026-12-10) Device verification

Installed the debug build on the Shield (1920x1080 px at 320 dpi = 960x540 dp) and walked
every screen with the remote. The compiler and the tests had all passed; seven defects
only the television showed, fixed in 4c11f8a:

1. The shell clipped its tabs — a weighted pill took half the row. Below 1100 dp the
   header drops the brand name and the Multiview label instead of a section.
2. A `FocusRequester` placed before `tvFocusable` did not bind and froze D-pad traversal
   on the selected tab. Removed; the search field hands Up back to the focus system.
3. The catalogue hero clipped its play button at the TV type scale, and posters were cut
   by the fold. 148 dp hero and 116 dp cells; `CatalogSizingTest` now pins the invariant.
4. The reference catalogue has no rail: the rail is gone, the chips carry the count.
5. Dead artwork painted a giant initials tile across the hero, and the placeholder palette
   was saturated. Tiles are tonal; the hero leaves the panel empty.
6. An empty filter replaced the whole screen, hiding the chips that caused it (found by
   accidentally switching "Favourites" on). Empty now lives inside the grid.
7. Multiview's "4x3" wrapped, the player printed "4,3 Mbps" with a decimal comma,
   playlist counts had no thousands separator and the guide ruler was not mono.

What the reference cannot give the app, and is not a defect:

- Channels and series have no broadcast still or poster: the spotlight carries the logo
  and posters fall back to tonal initials.
- Bitrate only exists for channels the player has measured; the rest show the estimate
  from the name.
- The design canvas is 1440x1024; a television is 960x540 dp, so one poster row plus its
  title is the maximum under the hero.

### L8 (2026-12-10) Focus and card names, from the viewer

L8.1 verbatim: "El focus sobre lo seleccionado muestra un rectángulo mas oscuro algo
feo, fijate en tus capturas y busca errores" and "Hay que hacer que los nombres de los
canales se vean completos, como en el diseño, si hay que poner la fuente mas pequeña se
hace".

Ampliated the captures to 3x and found the artifact was not the ring: `graphicsLayer`'s
`shadowElevation` without a shape casts a *rectangular* shadow, visible as a slab inside a
pill or a card. Removed from `tvFocusable` and `focusRing`.

The ring itself moved outside the tab (2 dp gap, `onSurface` colour): emerald on emerald
vanishes, and a dark green ring on the selected tab read as a box.

The Material ripple paints its state layer inside the clickable bounds — another rectangle
over a rounded shape. On a television `LocalIndication` is a no-op node; phones keep it.
First attempt crashed ("Cannot delegate to an already delegated node") because the factory
returned a singleton node: `create()` must return a new instance per clickable.

Channel cards: the name owns its line at `bodySmall` semibold and the telemetry moved
beside the programme, so `[ES] (En Pruebas) M+ LaLiga HDR` is no longer cut. The EPG pencil
left the card (mapping stays in the long-press menu), matching the reference's single star.

### L9 (2026-12-10) Second hunt for defects

L9.1 verbatim: "Busca mas fallos". Walked the guide, search and settings again with the
remote and at full resolution. Six fixed in 879a17e (guide overscan, guide density,
a ticking clock, mono ellipsis, two-line channel names, keyed search sections, and Down
escaping the search field).

Left alone on purpose, all pre-existing and outside the presentation layer:

- A recording whose window has passed shows as "Missed" forever with no delete action
  (only pending or running ones offer Cancel).
- The Recordings section prints "No recordings yet" under a header that lists a scheduled
  one: the label belongs to the finished list, not the scheduled one.
- After cancelling the last reminder, focus leaves the section and lands on the shell tab.

### L10 (2026-12-10) Account expiry and the player / multiview pass

L10.1 verbatim: "Falta la fecha de expiration de las listas de iptv, no lo mostramos en
ningun lado" and "Haz la pasada a conciencia que dijiste".

Done in 93cfa12:

- The playlist card shows the expiry date (updated / connections / guide / expires, as in
  the reference), in amber, red once passed, "—" when the panel never sent one.
- The account sentence keeps only expired, suspended and trial.
- Numbers and dates no longer follow the device locale: on a Spanish Shield the cards read
  "15.296" and "feb." inside an English screen, and the info panel "0,79 Mbps".
- Player: the timeshift bar was still white; the record dot is coral until it records.

Found and NOT fixed, because the fix is a focus-design change and not a style one:

- In Multiview the four quick actions of a tile cannot be reached with the D-pad. The tile
  is a focus target (it must be, for the initial focus and the whole-tile activation), and
  Compose's directional search leaves it for the header instead of entering its children.
  Tried and reverted: moving the actions to a bar above the grid (the bar was not
  reachable either) and moving the focus target to the tile's name bar (the initial focus
  was then lost). The actions still work with a pointer and the tile still activates,
  changes channel and full-screens with the remote.

### L11 (2026-12-10) Player: duplicated channel, unreachable error, no network

L11.1 verbatim, three reports: "Las acciones de cuando falla un canal no son accesibles
desde el mando y parecen antiguas con los botones azules"; "Queda raro el número de
canales donde está ahora mismo cortando una categoría"; "Al pasar de categorias el
selector se ve solo al pasar y no se queda bordeando en verde sobre el que estas".

L11.2 verbatim: "No hay ninguna comprobación de que tengas Internet, eso habría que
checkearlo al darle a reproducir piensa que hay fallo y es que no hay conexion".

L11.3 verbatim: "Al cambiar de canal sale arriba el canal y luego por encima otro mas con
el canal, esa info esta duplicada, me gusta la que es centrada y negrita, la que esta
cerca de la flecha de retroceso la quitaba".

Fixed in 497d236 and b2019a5:

- A live channel is named once: the zap banner keeps it, the header keeps the back arrow
  and the quick actions, and the channel number plus the picture move to the programme
  panel, into the slot the times leave empty when there is no guide. Films and episodes
  keep their title, which nothing else would show.
- The failed-playback overlay was unreachable because the player's preview key handler
  swallowed OK before it reached the buttons: the overlay now owns the keys, lands on
  Retry and uses the design's pills.
- `Connectivity.isOnline` (validated network) gives the overlay a "No internet connection"
  face and hides "Try another source", which is what sent viewers looking for a broken
  stream that was a dead network.
- The channel count moved out of the filter row; a selected chip rings in the surface
  colour, because an emerald ring on an emerald chip was invisible.
- The programme panel shows the time left, not the total length, and "Next" has a gap.

NOT verified on screen: the Shield dropped off the network (connection refused) after
the first three fixes, so the last batch is compile and tests only.

### L12 (2026-12-10) Live rewind budget

L12.1 verbatim: "En android tv no se puede mover hacia atras el directo y entonces lo de go
live no tiene mucho sentido. Lo suyo seria ir guardando en memoria o en ram un trozo para
poder retroceder, poder decidir cuantos mb destinar a eso".

Commit 679693c. The player already asked for a 120 s back buffer but never sized
Media3's allocator and did not retain from keyframes, so the request had nothing to hold.

- `AppSettings.liveRewindMb` (0 / 32 / 64 / 128 / 256, default 64) travels in the backup
  with a default so older files still import.
- `bufferProfile` now returns `targetBytes`; `IptvPlayer` calls `setTargetBufferBytes` and
  `setBackBuffer(15 min, retainBackBufferFromKeyframe = true)`. The bytes are the real
  knob, the duration is deliberately generous.
- `PlayerState.seekable` (from `isCurrentMediaItemSeekable`) hides "Go live" and the scrub
  bar when the stream has no DVR window.

The caveat is the important part: a live MPEG-TS stream is not seekable in Media3, so the
budget only buys anything on a source with a window (HLS with DVR). Switching the playlist
output to HLS is the lever. Not verified on a device: the Shield was offline.

### L13 (2026-12-10) The shield moved to 192.168.1.13, and the rewind test

L13.1 verbatim: "La .84 es la ip de ahora en shield. Mpeg-ts no será navegable para volver al
pasado pero si guardamos x mb al reproducir si que podremos volver atras".

Tested on the device with a live LaLiga TS channel:

- The OSD reports no scrub bar and no "Go live", which means `isCurrentMediaItemSeekable`
  is false for this stream: Media3 refuses to move a live progressive stream in time.
- A forced leftward drag (the app's own seek gesture, 900 px) did not rewind the feed: the
  broadcast clock went from 92:21 to 93:09, i.e. it kept running forward. The back buffer
  cannot override the window flag.

So the megabytes are necessary but not sufficient: they only buy something where the source
exposes a window (HLS with DVR). The test to confirm it is switching the playlist output to
HLS and watching `seekable` become true.

### L14 (2026-12-10) HLS test, and what "homemade rewind" would take

L14.1 verbatim: "Si" (go ahead with the HLS test) and "si no lo tiene no hay forma de hacerlo
casero? Aunque estemos viéndolo en directo no podemos ir guardando lo ya visto para
retroceder?".

Forced `outputFormat = HLS` (default flipped, built, installed, played) and opened Stream
info: the container still reads **MPEG-TS**, so this provider ignores the .m3u8 request (or
the ladder fell back). No HLS window, no DVR, `seekable` stays false. Reverted the default.

The three honest routes to "homemade rewind", cheapest first:

1. Provider catchup: if the channel publishes an archive, the guide's "Watch from start"
   already plays it. Nothing to build.
2. Record while watching: the app already records a channel to disk (the red button) and
   the recording scrubs. That is a timeshift, just not a transparent one.
3. Transparent DVR: tee the incoming TS into a ring file while playing and switch playback
   to it (or play from it with a delay). Feasible but it is a media-pipeline project, not a
   settings row: disk I/O on the box, a second source, and the position bookkeeping
   between the live edge and the file.

### L15 (2026-12-11) Timeshift: what the provider allows

L15.1 verbatim: "Disco por defecto y ram seleccionable. Todo configurable".

Built in 6801cc7, off by default:

- `TimeshiftRing` (sliding window: eviction by byte budget, minimum of two segments, HLS
  live playlist) with tests; `TimeshiftRecorder` (tee a live stream into segments + local
  playlist); `TimeshiftServer` (loopback HTTP for the RAM variant); settings for on/off,
  disk or RAM, and 128/256/512/1024 MB; the player switches to the local window when ready.

Measured on the Shield: the ring stops after its first megabyte and never becomes ready.
A second direct request to the same stream is refused outright. The provider does not
serve two concurrent streams, so a ring with its own connection cannot grow.

The architecture that fits this provider is a local proxy: one upstream connection, fanned
out to the player and the ring, with the playlist served from loopback. That is the next
slice; it also removes the "second connection" cost from the setting.

### L16 (2026-12-11) Timeshift works: local proxy, verified on the TV

L16.1 verbatim: "Sigue" (after the plan of a local proxy).

Commit 8ecbdb3. `TimeshiftProxy` opens the stream once and serves it to the player as a
live HLS playlist on loopback; the player never opens the upstream, so the account keeps a
single connection and the window is ours. Segments live in a `SegmentStore` (disk by
default, RAM selectable), the playlist is regenerated per request and whatever leaves the
ring is deleted.

Verified on the Shield: the ring grows, the OSD shows the scrub bar and an emerald
"Go live", and a drag shows the seek HUD at **0:32 / 2:36**, i.e. a real two-and-a-half
minute window after a couple of minutes of watching.

Defaults shipped: timeshift on, disk, 256 MB, all three configurable in Settings ->
Playback, and carried in the backup. If the upstream refuses, the playlist answers 302 to
the real stream so playback degrades to plain live instead of a dead window.

### L17 (2026-12-11) Timeshift cost, and the review it triggered

L17.1 verbatim: "Mide cuantos s nos hace ir por detrás" and "Da una revision completa con
capturas a todo y busca errores y mejoras y los aplicas".

Measured cost of the proxy, on the TV: at the edge the OSD reads **-0:00**, i.e. the picture
is at the newest published second. The delay the ring adds is one segment plus one playlist
refresh: 2 + 2 s with 1 MB segments, so the segment was cut to **512 KB (about 1 s)** and
the cost is now roughly **2 s** over the direct stream, plus the player's own live offset
that already existed.

Review findings, fixed in f0e0feb:

- Channel 1 had been recorded at **322.6 Mbps**: through the loopback the quality sample
  measured the local hop. The sample is skipped while the ring feeds the player, and
  `ChannelQuality` refuses measurements above 160 Mbps instead of showing them.
- A focused primary pill and a focused *selected* chip drew an accent ring on an accent
  fill, so focus "only showed while moving". Both ring in the on-surface colour now.
- The programme facts show the '-0:00' behind-live label of the design.

Pending, because the device stopped accepting input (`mCurrentFocus=null`, awake):
the focus rings after the colour change, the RAM variant on the box, and a fresh capture of
every screen.

### L18 (2026-12-11) Full sweep with captures, after the TV came back

Verified on the box (commit 44a0546 + this one):

- Focus rings: a focused primary pill ('Watch live') and a focused selected chip
  ('All channels') both show the light ring. The earlier invisible ones were a focus *order*
  problem: tvFocusable is composed and only sees a focus target that comes after it, so the
  clickable must stay below it. A temporary reorder broke it and was reverted.
- RAM timeshift: the ring lives in memory, served on loopback; scrub bar, 'Go live' and
  '-0:00' work exactly as with disk.
- Measured cost: '-0:00' at the edge; one 512 KB segment plus one playlist refresh, so about
  two seconds over the direct stream.
- Guide: the two-line channel name pushed the number out of the row; one line again.
- Multiview: with timeshift on by default, each pane would open its own ring and connection
  (4 streams, 4 budgets). Panes opt out; the ring belongs to the single-channel player.
- Quality sample: the loopback had been recorded as the channel (322.6 Mbps); the sample is
  skipped through the proxy and implausible measurements are no longer displayed.

### L19 (2026-12-11) Pending items closed, and the seamless mosaic

L19.1 verbatim: "Arregla lo pendiente. El multiview una vez seleccionado tenemos que poder tener
la opcion de poner una pantalla completa con las ventanas sin borde, para poder aprovechar al
maximo la pantalla".

Commit 09d8eec:

- Multiview 'Fill the screen': no gutters, no rounding, no header; Up restores the bar. Verified
  on the box with captures (1+3 layout filling the panel) and with the return.
- The layout switcher gives width to the new action so the toggle is not pushed off the row
  (it was, and unreachable).
- Tile actions on long OK, in a dialog, with the key-repeat handling of the channel list
  (Compose's combinedClickable long click does not fire from a remote).
- Posters move their title and facts onto the artwork under a gradient: the row of posters and
  names now fits above the fold, which was the last pending layout issue.

Not confirmed on screen this run: the long-press dialog. The television's key injection became
intermittent while navigating back into Multiview.

### L20 (2026-12-11) The three pre-existing Settings issues

L20.1 verbatim: "Adelante" (after listing them as the next slice).

Fixed:

- A MISSED or INTERRUPTED recording had no action and stayed in the list for ever. All rows
  are removable now (cancel for pending/running, delete for the rest). Verified: the stale
  "RTS Info · Missed" entry was deleted on the device.
- "No recordings yet" no longer appears under a scheduled entry; it belongs to the finished
  list. Verified in both states.
- Focus left Settings for the shell when the last reminder or scheduled recording was
  removed. Both sections now hold a FocusRequester on their header and ask for it when the
  list empties. Not exercised on the device: nothing was left to remove by then.

### L21 (2026-12-11) Second full sweep

L21.1 verbatim: "Ve mirando, haz otro analisis completo de pantallas".

Captured and read at full resolution: Live, Guide, Movies, Series, Search, Player,
Multiview, Playlists, Settings (plus earlier Series detail). Fixed in 8685658:

- Every poster's facts line read "ESPAÑA - …": the provider files categories as "country -
  genre" and the prefix ate the line. The poster and the hero now show the genre; the filter
  chips keep the full name, because two countries can share a genre and the filter must stay
  unambiguous.
- "Transparent" broke as "Transparen / t": a word wider than the text area. Tighter padding.

Seen and left alone, with the reason:

- A guide block whose start is scrolled out of view shows as an empty box: the title lives at
  the block's left edge, off-screen. Pinning it to the viewport needs a per-cell measurement
  pass; the viewer can scroll left to read it.
- The last filter chip on Live and Movies is clipped by the scrolling row's edge; the row
  scrolls, and the count no longer collides with it.

### L22 (2026-12-11) Deeper pass: lint, and the newest code read line by line

L22.1 verbatim: "MÃ¡s a conciencia".

Ran Android Lint over :app (91 findings, most of them older than this work) and read the
timeshift code again. Commit 6a9fbf0:

- Shell: `Configuration.screenWidthDp` replaced by the app's own width class.
- Guide clock: `mutableLongStateOf` instead of a boxed Long.
- TimeshiftProxy: the coroutine scope is cancelled on stop (one leak per channel change); the
  segment duration comes from the average throughput instead of a fixed 1.048 s, and
  `EXT-X-TARGETDURATION` from the real chunks (new test). The playlist file write was dead
  code once everything is served over loopback.
- Player panel: "Next" had "Next â€¦" left on a television; it has its own line now.

Lint errors left alone, all pre-existing and outside this work: Media3 `UnstableApi` usages
(20), `tvprovider` restricted APIs, the reminder notification permission check, and
`context.getString` in two snackbar paths. They deserve their own slice.

### L23 (2026-12-12) Every lint error, and the crash it uncovered

L23.1 verbatim: "Da igual que sea de otra obra, corrige todos los errors que encuentres".

Lint over :app: **23 errors -> 0** (91 findings -> 58, all warnings: newer dependencies, KTX
sugar, parameter order, targetSdk 35). Commit 1b5ed13.

The valuable part was not the list: the logcat of this session showed the app had **died twice
today** with `ConcurrentModificationException` in `TimeshiftRing.playlist`, called from the
loopback server. The ring is written by the copy thread and read by every HTTP request, and
`ArrayDeque` is not thread-safe; `MemorySegmentStore` had the same race. Both take a lock now,
and a play/pause/seek stress leaves the log clean (0 CME, 0 fatal).

Also fixed: the reminder notification without the API 33 runtime grant; `context.getString`
in composition for the snackbar and the Settings rail; Media3 `UnstableApi` opt-ins with
`androidx.annotation.OptIn` (the one lint recognises); `tvprovider` and
`MediaRouter.isDefaultOrBluetooth` restricted calls, suppressed where used with the reason.

### L24 (2026-12-11) Every library to its newest, and the toolchain that had to move with it

L24.1 verbatim: "Quiero todas las últimas versiones, si hay que migrar se migra".

The ceiling is not taste, it is the SDK: this machine's `sdkmanager` publishes up to
**android-36**, and every July-2026-and-later release of androidx (hilt-ext 1.4, lifecycle
2.11, navigation 2.10, work 2.12, datastore 1.3, paging 3.5.3, core-ktx 1.19, activity 1.13,
mediarouter 1.9, cast 23, Compose BOM 2026.09+) declares `minCompileSdk 37` and refuses to
build against 36. So each library was raised to the last version that still compiles against
36, which is what `checkDebugAarMetadata` says and not a guess.

What moved:

- Gradle 9.9.3 -> **9.9.4** (the warning that had blocked it before is gone now that the
  build is warning-free for other reasons).
- AGP 9.5.3 (already latest) **built-in Kotlin**: `android.builtInKotlin=false` and
  `android.newDsl=false` were silencing AGP's own Kotlin and keeping the legacy DSL alive.
  Both flags and the `org.jetbrains.kotlin.android` plugin are gone; the project now uses
  `com.android.application`/`library` + the Compose and serialization plugins, as AGP 9
  documents.
- Kotlin 2.2.10 -> **2.3.21**. 2.4 is the ceiling for KSP (`symbol-processing-gradle-plugin`
  2.3.15 is built against the 2.3 Analysis API; 2.4 dies with `NoClassDefFoundError:
  kotlin.internal.PlatformImplementationsKt`) and 2.5 is the ceiling for Hilt (2.61 reads
  Kotlin metadata up to 2.4.0 and rejects 2.5.0). Two independent walls, same conclusion.
- KSP 2.2.10-2.0.2 -> **2.3.15** (KSP2, no longer tied to a Kotlin version). Metaspace went
  from 512m to 2g: KSP2 runs in the daemon and the first full build OOM'd.
- OkHttp 4.12.0 -> **5.4.0** (5.5.1 wants compileSdk 37). Two real behaviour changes:
  `Response.body` is never null (five call sites simplified), and a rejected certificate now
  hides *inside* the `ConnectException` OkHttp throws for the aggregated route failure —
  `isUntrustedCertificate()` walks `suppressed` too, or the app would have shown a plain
  connection error where the "trust this certificate" hint belongs.
- Coil 2.7.0 -> **3.5.0** (3.6+ wants compileSdk 37). Packages are `coil3.*`, the network
  stack moved to `coil-network-okhttp`, `ImageLoaderFactory` became
  `SingletonImageLoader.Factory`, and crossfade left `ImageRequest` for the loader.
- androidx: core-ktx 1.18.0, activity 1.12.4, lifecycle 2.10.0, navigation 2.9.8, work
  2.11.2, datastore 1.2.1, paging 3.5.0, hilt-ext 1.3.0, tv-material 1.1.0, Compose BOM
  **2026.06.01**, coroutines 1.11.0, serialization 1.13.0.

Still above the ceiling, and knowingly left: the SDK-37 set above, Kotlin 2.5 (Hilt), KSP
2.4 (needs Kotlin 2.4), OkHttp 5.5.1 and Coil 3.6+ (SDK 37). They are 26 lint warnings and
all of them are the same warning: a newer version exists that this SDK cannot build.

Verification: `:app:assembleDebug`, `:core:testDebugUnitTest` (323 tests) and
`:app:testDebugUnitTest` green with **zero compiler warnings**, `:app:lintDebug` **0 errors**.
On the Shield: Live TV, Movies and Guide render, channel 1 plays through the timeshift proxy
with its scrub bar and "Go live", and the crash buffer is empty.

### L25 (2026-12-11) SDK 37 was there all along, under a different name

L25.1 verbatim: "¿Por qué no podemos instalar el sdk 37? Busca info".

It was not the SDK repository: it was the package id. Android now ships **minor API
levels**, so the platform is published as `platforms;android-37.2`, and the bundled
`sdkmanager` only parsed `repository2-1.xml`, the legacy index that stops at 36. The new
`cmdline-tools` reads `repository2-3.xml`, which lists `37.2`, `37.2-beta*`, `37.2-ext25`
and `38.0-beta1`. Installing `platforms;android-37.2` and `build-tools;37.0.0` was all that
"SDK 37 cannot be installed" ever was.

With the platform in place, AGP 9 has the DSL for it: `compileSdk = 37` plus
`compileSdkMinor = 2`. That single line cleared every `minCompileSdk 37` refusal, so the
list L24 had to hold back went in: hilt-ext 1.4.0, core-ktx 1.19.1, activity 1.13.0,
lifecycle 2.11.1, navigation 2.10.2, work 2.12.0, datastore 1.3.0, paging 3.5.3,
mediarouter 1.9.0, cast 23.0.0, OkHttp 5.5.1 and Compose BOM **2026.12.00**, with
`targetSdk = 37`.

Two ceilings survived, and both are one wall: **Hilt 2.61 cannot read Kotlin 2.5 metadata**,
so the compiler stays at 2.3.21, and therefore Coil stops at **3.6.3** (3.7.0 is built
against Kotlin 2.5 and drags a 2.5 stdlib the 2.3 compiler rejects). KSP has no 2.4 build,
which is the same 2.3 ceiling from the other side.

Compose 2026.12 deprecates two APIs the app used, so the migration came with it:

- `Slider(value, onValueChange, …)` -> `SliderState`. The scrub bar now works in 0..1 and
  the label still shows the real time; the buffer row keeps its 0.5..10 range, 18 steps.
- `VisualTransformation` -> `SecureTextField`, **except** that the secure field has no
  `readOnly`, and `readOnly` is exactly what keeps the television keyboard closed until OK.
  Rather than break that flow, the mask is named once in `core/ui/MaskedText.kt` (where the
  deprecation is acknowledged and explained) and the fields take a `secure` flag. The two
  copies of the PIN field became one `PinInputField`.

Lint: **0 errors, 4 warnings**, all "a newer version exists" (Kotlin 2.5 and Coil 3.7, the
Hilt wall). Compiler: zero warnings. Tests: 323 green. On the Shield: Live TV, Movies,
Guide, the player HUD with a scrub bar that moves, the buffer slider from 1.5 s to 6.0 s,
the masked PIN field with its keyboard, and the add-playlist form; crash buffer empty.

### L26 (2026-12-11) The wall was two releases behind, not a dead end

L26.1 verbatim: "Arregla el muro".

L25 left the project at Kotlin 2.3.21 because Hilt 2.61 cannot read Kotlin 2.5 metadata.
Re-checking the two assumptions behind that:

- **KSP**: 2.3.15 *does* run with Kotlin 2.4 and 2.5. The `NoClassDefFoundError:
  PlatformImplementationsKt` seen in L24 was the legacy `kotlin-android` plugin, not KSP;
  once AGP 9 built-in Kotlin owned the compilation, KSP 2.3.15 compiled both.
- **Coil**: 3.7.0's own classes carry Kotlin **2.3** metadata. The only thing that failed on
  a 2.3 compiler was the `kotlin-stdlib:2.5.0` it depends on. With a 2.5 compiler it is
  simply fine.

The remaining wall was real but narrow: Hilt reads metadata up to 2.4.0. The compiler now
writes **2.4 metadata** (`-Xmetadata-version=2.4.0`) while compiling with **Kotlin 2.5.0**.
It is a bridge with a comment saying so; it goes away when Dagger's shaded
`kotlin-metadata-jvm` catches up. Kotlin 2.5 language features that need newer metadata
(context parameters and friends) cannot be used until then — none are used today.

Kotlin 2.5 brought its own warnings, all fixed rather than silenced:

- 34 `runCatching` calls whose `Result` was dropped. They are fire-and-forget by design
  (SAX features, PiP requests, focus requests), so they call `bestEffort { }` in
  `core/common/BestEffort.kt`, which keeps the behaviour — including catching `Throwable` —
  and states the intent.
- One `if (dead) Unit else { image }` in the hero banner, now an inverted condition.
- Two tests that built a `zipWithNext` list for its side effect.

Also dropped `android.defaults.buildfeatures.buildconfig`, which AGP 9 removed and warned
about on every configuration.

Final state: **Kotlin 2.5.0**, KSP 2.3.15, Coil **3.7.0**, Compose BOM 2026.12.00, compileSdk
37.2, targetSdk 37, OkHttp 5.5.1. Compiler warnings: **0**. Lint: **"No issues found"** (0
errors, 0 warnings) for the first time in this work. Tests: 323 green. On the Shield: Live TV
with logos, Movies with posters, channel 1 playing through the timeshift proxy with its scrub
bar, crash buffer empty.

L26.2 addendum: the last `VisualTransformation` was a dead copy of `PinDialog` under
`core/ui/components`, with no callers (Live TV imports the app one). Deleted. Also noted for
whoever hits it: KSP2's incremental snapshot cache fails on a forced `--rerun-tasks` rebuild
("Number of loaded files in snapshots differs"); the same task succeeds on the next run, and
clean builds are unaffected. It is a KSP2 cache quirk, not a code problem.
