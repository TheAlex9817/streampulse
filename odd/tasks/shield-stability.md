# Playback stability and Shield validation
Branch fix/shield-stability from 5e2be87; ask-on-risk, estimate 550 authored lines.
Runner: offline Gradle JVM and Android test builds; physical runs require an authorized Shield.

## Specs
S1 “Reproducir y corregir los cinco posibles defectos.” Check stale playlist cache, numeric zapping outside a category, same-channel catch-up, background audio transitions and replayed deep links. Fix only reproduced issues.
S2 “Instrumentar el rendimiento real del reproductor.” Measure time to first rendered video frame, not readiness.
S3 “Ejecutar pruebas de estrés con 1.000 cambios de canal.” Separate local control-path results from actual playback.
S4 “Comprobar reproducción continua durante varias horas.” Use a local fixture without clearing app data.
S5 “Validar navegación, consumo de memoria y recuperación de errores en la Shield.” Report missing physical evidence explicitly.

## Tasks
T1 S1 delegated session fixes (shared controller, sequential inside unit), risk 4 — complete, 12 focused tests green
T2 S1 delegated independent activity recreation fix — 3c02555, four tests green
T3 S2-S5 delegated independent instrumented playback tests — compile green, runtime pending
T4 S3 inline local stress check after T1 — 1000 zaps passed; physical playback remains in T3
T5 S1-S5 delegated long build and independent verification; inline device coordination — working, Shield authorized and connected

## Log
L1 Adelante orquesta
L2 Accepted preceding proposal. Parallel DeepSeek units own disjoint session, launch and device-test files. Parent owns Git and integration. No physical target visible on last ADB check; do not reset user data.
L3 Consumed link reopened after recreation (orientation 6 instead of -1); saved pending link fixes it. New same-ID intents still open. Medium under_budget; 162 authored lines.
L4 Session RED failures fixed: stale cache, category escape, catch-up ignored and background service leak. Stress test confirmed 1000 changes kept one player and handle with each target published. Full local suite: 587 green. Independent verifier unavailable due configured model usage limit; parent reviewed and spot-checked.
L5 Native risk/resilience/reliability review approved and acknowledged on 7be800e. Advisory coverage warnings: unconsumed deep-link recreation, adopt while backgrounded, fixed-sleep adopted test; collector has no error isolation. Harness corrected to use renderTimeMs and decoder counters; APK and test APK compile green.
L6 Shield 192.168.68.87:5555 verified NVIDIA Android TV Android 11 with existing 0.8.2; user authorized debug install and extended local testing. Never clear existing data.
