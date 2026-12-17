# Playback stability and Shield validation
Branch fix/shield-stability from 5e2be87; ask-on-risk, estimate 550 authored lines.
Runner: offline Gradle JVM and Android test builds; physical runs require an authorized Shield.

## Specs
S1 “Reproducir y corregir los cinco posibles defectos.” Check stale playlist cache, numeric zapping outside a category, same-channel catch-up, background audio transitions and replayed deep links. Fix only reproduced issues.
S2 “Instrumentar el rendimiento real del reproductor.” Measure time to first rendered video frame, not readiness.
S3 “Ejecutar pruebas de estrés con 1.000 cambios de canal.” Separate local control-path results from actual playback.
S4 “Comprobar reproducción continua durante varias horas.” Use a local fixture without clearing app data.
S5 “Validar navegación, consumo de memoria y recuperación de errores en la Shield.” Report missing physical evidence explicitly.
S6 Stress test on Shield found an uncaught `java.net.SocketException: Broken pipe` at `TimeshiftServer.serveSegment`. A disconnected player socket must not terminate the app; isolate per-client failures and pin with a regression test.
S7 The Shield long run failed at 120 s because `LocalTsServer(continuous = true)` replays an 8-second clip without advancing PTS/DTS/PCR or pacing. Make the test fixture a valid continuous local stream; keep production code unchanged and rerun on device.

## Tasks
T1 S1 delegated session fixes (shared controller, sequential inside unit), risk 4 — complete, 12 focused tests green
T2 S1 delegated independent activity recreation fix — 3c02555, four tests green
T3 S2-S5 delegated independent instrumented playback tests — all four tests and four regression probes verified on Shield
T4 S3 inline local stress check after T1 — 1000 zaps passed; physical playback remains in T3
T5 S1-S5 delegated long build and independent verification; inline device coordination — 588 JVM tests, 3-hour Shield run passed; review acknowledged
T6 S6 delegated TimeshiftServer disconnect crash fix, risk 4 — ac347b9, 7 focused tests and Shield 1000-zap rerun green
T7 S7 delegated continuous TS fixture fix, test-only — 3-minute and 3-hour Shield passes

## Log
L1 Adelante orquesta
L2 Accepted preceding proposal. Parallel DeepSeek units own disjoint session, launch and device-test files. Parent owns Git and integration. No physical target visible on last ADB check; do not reset user data.
L3 Consumed link reopened after recreation (orientation 6 instead of -1); saved pending link fixes it. New same-ID intents still open. Medium under_budget; 162 authored lines.
L4 Session RED failures fixed: stale cache, category escape, catch-up ignored and background service leak. Stress test confirmed 1000 changes kept one player and handle with each target published. Full local suite: 587 green. Independent verifier unavailable due configured model usage limit; parent reviewed and spot-checked.
L5 Native risk/resilience/reliability review approved and acknowledged on 7be800e. Advisory coverage warnings: unconsumed deep-link recreation, adopt while backgrounded, fixed-sleep adopted test; collector has no error isolation. Harness corrected to use renderTimeMs and decoder counters; APK and test APK compile green.
L6 Shield 192.168.68.87:5555 verified NVIDIA Android TV Android 11 with existing 0.8.2; user authorized debug install and extended local testing. Never clear existing data.
L7 Physical regression probes 4/4, first frame median ~80 ms, nav/recovery pass. 1000-zap stress crashed debug app with uncaught Broken pipe from TimeshiftServer request thread while serving a segment. T6 to reproduce and isolate failure before rerun.
L8 T6 fixed and committed ac347b9; 588 JVM tests green. Shield rerun: 1000/1000 targets published in 23175 ms, 1000 media transitions, 107 rendered first frames, final latency 92 ms, no errors. T7: Shield 3-hour test stopped at 120079 ms with provider-stopped-video because test fixture repeated 8 s clip without monotonic timestamps and sent far faster than realtime; production code unchanged by this correction.
L9 Fixture rewrites PTS/DTS/PCR and continuity counters across loops and paces at realtime after 2 s prebuffer; non-continuous path unchanged. Shield 3-minute run: 1701 video frames (10 fps), 3 checks, zero drops, Playing, memory 259851 → 270278 KB with peak 270868. Starting 3-hour run with production APK from ac347b9 (contains all fixes).
L10 3-hour Shield run passed: 10800000 ms, 180 checks, Playing at end, 107901 video frames rendered, droppedFrames 0, errors 0. PSS 258726 → 273384 KB final, peak 302352 KB (+43626 KB, below 128000 KB test limit). Final report: docs/deep-optimize/shield-stability.md. Native review for ac347b9+ff1c38b approved and acknowledged; advisory warnings are follow-ups, not blockers. Work complete locally; not pushed.
