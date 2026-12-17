# UX fixes on fix/ux-tv-mobile
Base 4f3e29a; ask-on-risk, ~350 lines; ./gradlew testDebugUnitTest --offline
## Specs
S1 “Ok orquesta todas las correciones” — “Suspender el temporizador mientras estén abiertos.” Include Cast, tracks, speed and overflow.
S2 “Mantener visibles el logo, número y nombre del canal.” Live controls including EPG.
S3 “Gestionar el foco como un diálogo modal.” Info: close, scroll and return focus.
S4 “Unificar los indicadores de foco.” TV empty state, picker, mapping, management, PIN, profiles and settings.
S5 “Activarlo únicamente al pulsar OK.” Add playlist keyboard on TV.
S6 “Garantizar áreas táctiles de 48 dp y adaptar las filas al espacio disponible.” Poster favorite, search clear and filters, channel actions and tune, IconPill, labelled accent choices and profile actions.
## Tasks
T1 S1-S3 delegated parallel player unit, done e9f13ca
T2 S4-S6 delegated parallel non-player controls, done 0222cb1
## Log
L1 Ok orquesta todas las correciones
L2 Disjoint UI surfaces. Check local tests and compilation; report device-only limits.
L3 T1 RED 3 failed, GREEN 7 passed. 252 lines, medium under_budget. Physical remote and Cast not tested.
L4 T2 RED 7/8 failed plus narrow profile failure, GREEN 9/9. Combined 723 lines, medium under_budget. Risk: none.
L5 Isolated executor timed out. ./gradlew --offline --max-workers=1 testDebugUnitTest passed 87 app + 513 core, no skips. Device focus, IME and touch checks outstanding.
