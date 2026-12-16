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
T1 S1 delegated session fixes (shared controller, sequential inside unit), risk 4 — working
T2 S1 delegated independent activity recreation fix — working
T3 S2-S5 delegated independent instrumented playback tests — working
T4 S3 inline local stress check after T1 — pending
T5 S1-S5 delegated long build and independent verification; inline device coordination — pending

## Log
L1 Adelante orquesta
L2 Accepted preceding proposal. Parallel DeepSeek units own disjoint session, launch and device-test files. Parent owns Git and integration. No physical target visible on last ADB check; do not reset user data.
