# Measured optimization of IPTV Player 0.9.0
Branch perf/iptv-090-pass from ea4aca4; ask-on-risk, estimated 350 authored lines.
Runner: ./gradlew testDebugUnitTest --offline; core benchmark classes.

## Specs
S1. “@deep-optimize del proyecto siendo tu el planificador y lanzando a deepseek de worker” — local project pass; parent plans and verifies, DeepSeek executes delegated units.
S2. “No deletion or refactor without a test pinning the behavior first.” “Every bug or edge case gets a failing test (RED) before its fix.”
S3. “No perf claim without a before/after benchmark in this session: same environment, warmup, ≥5 runs, median and variance.”
S4. “Never change public APIs, persisted formats, or security code without explicit approval.” “Architecture rethink is proposal-only until approved.”

## Tasks
T1 S1 delegated parallel map — acc6350 passive
T2 S1,S3 delegated suite and baseline (long runs) — green 571 tests, 29 measurements
T3 S1,S4 inline dependency inventory, isolated upgrades if verifiable — working, risk 5 (AndroidX dependencies)
T4 S2,S4 delegated independent fixes if disjoint, otherwise inline — pending
T5 S2 inline simplification after analysis — pending
T6 S2,S3 inline measured optimization after profiling — pending
T7 S4 inline design evaluation — pending
T8 S1-S4 inline polish, delegated long checks — pending
T9 S1-S4 inline report — pending

## Log
L1 @deep-optimize del proyecto siendo tu el planificador y lanzando a deepseek de worker
L2 Clean main at ea4aca4. Tracked production Kotlin: 34,444 lines (`git ls-files '*/src/main/*.kt' | xargs wc -l`). Prior reports are not baseline measurements.
L3 Map: check floating audio ownership and OTC null handling. Measure playlist staging before considering redundant category resolution. Device reset excluded.
L4 JDK 27, offline rerun, 60 app + 511 core green. Five runs after warmup, ms median / variance (ms²): apply diff 1139.62 / 115.70; HTTP refresh 1301.31 / 1596.95; insert at top 1096.87 / 57.26.
L5 Google Maven and Central metadata by catalog version group plus Gradle current: only core-ktx 1.19.1 → 1.20.0 and mediarouter 1.9.0 → 1.9.1 newer. No lockfile. Test as one AndroidX runtime group.
