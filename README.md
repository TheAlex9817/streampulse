# StreamPulse

StreamPulse is an IPTV player for Android phones and Android TV, built with Jetpack Compose and Media3.
The goal is a player that goes past TiViMate and IPTV Smarters: fast zapping on a
20k-channel list, a usable EPG grid, playlists that refresh themselves, and a real
movie/series library.

This README describes the app as it stands: playlist management, live TV, XMLTV
EPG, background sync, VOD and series, plus the player, multiview and TV features
listed below.

## Quick path

```bash
# Requirements: JDK 17+ and Android SDK 37 (compileSdk 37.2). Everything else is in the wrapper.
export JAVA_HOME=/path/to/jdk-21

./gradlew :app:installDebug          # build and install on the connected device
./gradlew testDebugUnitTest          # full unit suite (app + core), no device needed

adb shell am start -n com.iptvplayer.debug/com.iptvplayer.MainActivity
```

First run: **Playlists → Add playlist**, paste the link your provider gave you, and
the app decides whether it is an M3U file or an Xtream Codes portal. The XMLTV
guide is picked up from the playlist itself (`url-tvg`) or from the optional
XMLTV address field.

## What works today

| Area | Behaviour |
|------|-----------|
| Playlists | M3U link and Xtream Codes, auto-detected from the URL. The playlist link can also be an XSPF, an OTC JSON or an Enigma2 bouquet: the format is sniffed from the content, not the extension. The guide field accepts several XMLTV sources separated by commas; an M3U header that declares several is honoured too. Enable/disable, refresh, delete, per-playlist EPG URL and User-Agent. A failed import no longer leaves an empty playlist behind. |
| Add playlist from phone | On TV, “Send from phone (QR)” starts a one-shot LAN server and shows a QR. The phone opens a small form, submits the URL/credentials and the TV adds and imports the playlist automatically. The server stops after one POST or five minutes and only answers its random path token. |
| Live TV | Paged channel list (phone: filter chips, TV: category rail), per-playlist filter, now/next programme on every row, empty states that tell "still loading" from "nothing imported". A Radio chip keeps only audio-only channels, and user tags filter the same way. |
| Movies | Poster grid with category and playlist filters, same browsing behaviour as the channel list. Plays in the player with prev/next across the movie list. |
| Series | Poster grid, then a detail screen with seasons and episodes. Episodes are fetched lazily from the provider the first time a series is opened and cached, so importing a 5k-series playlist does not mean thousands of requests. Flat M3U series (a single stream) degrade to a play action instead of pretending to have episodes. |
| Player tuning | Low latency mode (Settings) switches to TiViMate-style aggressive buffers (1 s min / 2.5 s max) for fast zapping; stable mode keeps the user-configurable buffer. 8 s connect timeout for fail-fast zapping, 100 MB on-disk cache for VOD (re-play and seeking no longer re-download), HTTP/2 multiplexing via OkHttp. The panel refresh rate is matched to the stream by requesting a display mode from the window (verified on a Shield: 4K 59.94 → 4K 50 for 25 fps), which is the only mechanism Android TV honours; leaving the player restores the previous mode. |
| Timeshift | Rewind within the back buffer (120 s in stable mode) via a seek bar in its own timeshift bar below the programme panel for live streams; Go live sits there instead of with the programme information. Pause/resume already supported. |
| Recording | Record the current stream to a file from the player overlay (a Record toggle), or program a recording from the guide (one-off, daily or weekly). Scheduled captures run in the background with a foreground notification, land in the storage you chose (Settings → Playback), and report their real outcome: completed, interrupted (partial file kept) or missed. Recordings are listed in Settings with size and delete. |
| Catch-up | A past programme in the guide opens the provider archive. The URL follows the provider's archive type (`catchup-type`: `shift`, `append`, `archive`, `timeshift`, `flussonic` variants, `xc`) with the usual template variables, or its explicit `catchup-source` template; Xtream panels get the timeshift path. The action only appears for a programme that already started and is inside the archive window the provider declares. |
| Profiles | Multiple user profiles with name, avatar and optional 4-digit PIN. Manage them from Settings → Profiles. |
| Parental PIN | A 4-digit PIN can be set in Settings. |
| Guide | XMLTV grid (channels as rows, one scroll for the whole grid), opens scrolled to "now" with live progress, day picker, manual "Sync guide". |
| EPG import | Streaming parser: gzip and BOM aware, imports in batches, keeps a configurable window of days. A playlist can declare several guide sources (an M3U header often does); all of them are imported into the same window, and one broken source does not discard what the others wrote. |
| EPG mapping | When a channel's tvg-id does not match the guide, tap the edit icon on its row to bind it to one of the XMLTV ids present in the imported guide; clear the mapping any time. The now/next label refreshes immediately. |
| Search | Channels, movies and series by name, plus programmes via an SQL JOIN; a programme hit opens the channel at that point, a movie plays and a series opens its detail. |
| Favourites | Star channels, movies and series; the star survives a playlist refresh (keyed by `uid` and `kind`, so a live and a movie channel cannot collide). A “Favourites” chip filters any browse screen to starred items only. |
| Channel management | From a channel's row: rename it, give it a manual number, tag it, or hide it. Tags become filter chips. A group manager renames, reorders and hides categories (hidden ones included, so it is reversible). A per-channel guide offset fixes a provider whose EPG clock is off, and one action in Settings hides the SD twin of every HD channel. A logo pack (a ZIP of images named after the channels) replaces the provider logos, matched by channel name. The provider's own values are never overwritten, and a playlist refresh keeps your choices. |
| Subtitles & audio | Subtitles can be turned on globally with a text size, colour and edge style, or per channel by setting an audio/subtitle language on it; the channel's choice wins over the global one. A local subtitle file (SRT/VTT/SSA) can be added to the stream that is playing from the tracks menu. An audio delay (0-2 s) corrects lip-sync by inserting a PCM delay line into the audio sink, and is only wired when it is set. A button in the player overlay hands the stream to another app (VLC, MX Player) with the right MIME type. |
| Background audio | Radio channels (detected by their label or an audio extension) and any channel when Settings → Playback says so keep playing with the screen off: the player holds a network wake mode and a foreground media-playback service exposes a MediaSession, so the notification, the headset buttons and the system media controls can play, pause and zap. |
| Player controls | The overlay fades and slides in over a cinematic scrim, groups transport apart from actions, and keeps its icons readable on the dark dock. The programme panel shows what is on air, its progress and time left, the next programme and the measured resolution, codec and bitrate; timeshift lives in a separate bar. Live channels open a side guide that keeps the picture visible (a full-width sheet on a narrow phone): now/next and progress load only for rows on screen, recent channels are session-only and scoped to the active profile and playlist, and hidden or parental-locked channels stay out. Moving focus in the guide never tunes until OK or a tap; Back closes it and returns focus to the controls. Episodes and VOD keep the picker with the current-item number badge and NOW label. Zapping from the remote shows a compact banner with logo, number, name, progress, next programme and a no-guide fallback instead of opening the guide. Typing a channel number shows it as an OSD and jumps to that channel after a short pause, searched across the permitted playlist. The arrow keys can zap or seek (Settings). The options menu sets speed, sleep timer, audio delay, decoder and Lanczos upscaling live. On a phone, double-tap plays or pauses, a horizontal swipe seeks inside the buffer (with a time HUD), a vertical swipe changes the volume, and the secondary actions collapse into one overflow menu. |
| Reminders | Set a reminder on a guide programme from its dialog; it fires a notification a few minutes before it starts. Upcoming reminders are listed in Settings with cancel. |
| Chromecast | A Cast button in the player overlay (MediaRouteButton). Full CastPlayer switching needs a Chromecast device to verify. |
| VPN | Settings shows whether a VPN is active. The app already works through VPNs. |
| Stalker portals | Stalker / Ministra / MAG portals supported (MAC-based auth, live channels imported). |
| Backup & restore | Export playlists, profiles and settings to a JSON file (Storage Access Framework); import restores them. |
| Local files | M3U files can be picked from storage via the add-playlist screen. |
| Background sync | WorkManager: periodic playlist refresh, periodic EPG sync, one-off refresh from the UI, and a stale-data refresh when the app starts. Conditional GET (`ETag`/`Last-Modified`) skips unchanged playlist files and guides, and automatic syncs can be restricted to Wi-Fi. |
| Incremental import | A refresh updates channels in place by `uid` and deletes only the ones that disappeared, so 20k-channel panels do not rewrite the whole table (and cached episodes survive). Manual EPG mappings are stored outside the stream row and re-applied after a refresh. |
| Resume | Movies and episodes save their position every 10 s and resume where the viewer left them; a finished item drops out of the history. |
| Picture-in-Picture | Phone playback enters PiP with the correct aspect ratio and a smooth source-rect transition; the chrome and controls hide and playback continues. Android 12+ uses auto-enter. |
| Multiview | A user-chosen mosaic — 1, 1×2, 2×1, 1+2, 1+3, 2×2, 3×2, 2×3, 3×3, 4×2 or 4×3 (up to twelve tiles, with a warning past nine) — with any channel in any tile, remembered across restarts. Each tile has its own player; tap one to carry the audio, then swap, replace, expand or remove it. In PiP only the focused tile is shown, because Android provides one PiP window per app. |
| Floating windows | From a live channel, add up to three mini-players over the full-screen video: drag to move (snaps to the nearest corner), drag the corner handle to resize, tap to promote, double-tap for S/M/L, long-press or OK for the promote/size/corner/close menu. Floating players are muted; the main channel keeps the audio. They keep the source quality by default (Settings → Playback can cap them at 480p for weak boxes). Positions and sizes are remembered per channel. |
| Settings | Theme (dark/light/system), night mode, screen brightness, hardware decoding, tunneled playback, buffer size, audio language, subtitle style, User-Agent, Xtream output format (TS/HLS), refresh interval, EPG days, Wi-Fi-only sync. |
| Android TV | Leanback launcher entry plus banner, focus-driven D-pad navigation, navigation rail instead of a bottom bar. Channels you pin from their row menu are published to the TV home screen as one "StreamPulse" row of cards; selecting a card deep-links back into the player. |

## Live TV controls

| To… | Use… |
|---|---|
| Find a programme | **Live home** shows a resume suggestion, favourites and upcoming programmes when available. Favourites belong to the playlist. |
| Check a channel before tuning | Enable **Preview**, then linger on a channel with the remote or choose **Preview channel** by touch. Preview is muted and stops when main playback starts. It uses the last known provider capacity, not a live check. |
| Change remote shortcuts | In **Settings → Remote buttons**, assign short, long or double presses. Back, digits and system keys stay reserved. The D-pad still navigates open menus. Reset to restore defaults. |
| Compare sources | Open **Stream info → Source stability**. Live playback records interruptions, failures and measured quality per profile and playlist. The player uses this history to rank alternatives without probing idle channels. |
| Watch several events | Select channels from programme details in **Guide**, then open **Multiview**. Device and provider limits apply. Pin a tile's audio to keep listening while focusing another tile. Adjust delay manually on seekable feeds. |
| Replay a moment | Choose **Replay 15s** or **Replay 30s** for a muted second window. Replay requires enough locally buffered video and a spare decoder. It is unavailable while casting. |
| Hide results | Toggle **Anti-spoiler** in the guide or player. It hides programme text for this session, not scores in the broadcast itself. |
| Adjust live sound | Enable **Volume leveling** or dialogue enhancement in Settings before starting a new player. Both default to off. Unsupported audio formats pass through unchanged. |
| Use a paired phone | Use the PIN-protected remote for section navigation, search text, playback controls, now/next information and sending a channel to Multiview. Use matching, unambiguous channel names on both devices. |

## Out of scope

Full CastPlayer switching needs a Chromecast device to verify. Full DVR (rewind
hours) and proper container muxing are also out for now.

## Architecture

| Topic | Decision |
|-------|----------|
| Modules | `:app` holds the Compose screens and feature ViewModels; `:core` holds Room, parsers, playback, WorkManager and the shared UI components. Packages split by feature (`feature/live`, `feature/movies`, `feature/series`, …) over shared `core/{data,player,ui,work,di}`. |
| Models | Room entities are the domain models. Avoids a mapping layer that would only add noise at this size. |
| Streams | Stable `uid` per stream (URL + name), so a refresh deduplicates instead of duplicating. `sortIndex` is assigned at import and is the zapping order. |
| EPG keys | Programmes are tied to the raw XMLTV channel id through `Stream.epgKey`, so the grid does not depend on tvg names matching channel names. |
| Parsers | Hand-written: a streaming M3U reader with charset sniffing, and a SAX XMLTV reader with gzip/BOM sniffing that flushes in batches. |
| Xtream | Defensive `JsonElement` parsing (panels lie about types), base64 titles decoded, live URLs built at import time. Series episodes come from `get_series_info` per series and are fetched on demand, not at import. |
| Player | `IptvPlayer` wraps ExoPlayer and retries across container guesses; buffer/decode/audio settings come from DataStore. Episodes are played through the same player via a `play(url, kind)` entry point. |
| Navigation | One `NavHost` with type-safe `@Serializable` routes. The bottom bar / rail is a sibling of the `NavHost`, so hiding the chrome never rebuilds the back stack. Phones keep the five viewing sections in the bar and move playlists/settings to a top bar; TVs get everything in the rail. |
| DI | Hilt, with `SyncScheduler` as the single place that decides when background work runs. |

## Testing

- `./gradlew testDebugUnitTest` runs the full JVM unit suite for both modules:
  no device needed. It covers the
  M3U, XMLTV, XSPF/OTC/Enigma2 and Xtream parsers, Room/Robolectric database and
  migration tests, multi-source EPG staging and sync, backup/restore, background
  workers, favourites, player and timeshift logic, LAN sync, and the feature
  ViewModels (live resume, player zapping/episode switch, multiview).
- `./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' --tests '*RoomBenchmarks*' --tests '*PlaylistImportBenchmarks*' --tests '*EpgImportBenchmarks*' -i --rerun-tasks`
  runs the parser, database and loopback HTTP import benchmarks. Timings
  include the median, mean and variance. See the [0.9.0 measurements](docs/deep-optimize/optimization-090.md).
- Manual device testing runs against two local fixtures: an M3U plus a `guide.xml`
  served over HTTP (`python3 -m http.server`) and a fake Xtream panel
  (`/tmp/opencode/xtream/panel.py`), both reached from the phone with
  `adb reverse`. The fixtures include a local MPEG-TS channel, an HLS channel, a
  404 channel, movies and series, so playback, error handling, zapping and the
  episode tree are all exercised.

## Conventions

- Conventional Commits, no AI attribution in messages.
- Code, comments and UI strings in English.
- Room schemas are committed under `core/schemas/`.

## Next step

The measured optimization pass lives in `docs/deep-optimize/`; the pending
architecture proposal awaits operator approval there. Full CastPlayer switching
still needs a Chromecast device to verify. Full DVR (rewind hours) and proper
container muxing remain out of scope.
