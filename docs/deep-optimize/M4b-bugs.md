# Deep Optimize — Milestone 4b: Bugs & Edge Cases Follow-up

**Task**: T5 (close deep-optimize M4 finding F4 on StreamPulse)
**Date**: 2026-12-15
**Base commit**: `d1517bd` (Milestone 4 — correctness bugs)
**Workspace**: `/home/alexis/Documentos/git/iptvplayer`
**Reference**: `docs/deep-optimize/M4-bugs.md`

## 1. Finding under verification

M4 recorded finding **F4**:

> `XmltvParser.ProgrammeHandler` increments `channelCount` twice per `<channel>`
> element, so `XmltvStats.channels` (and any channel count derived from it) is
> doubled.
> Evidence: `XmltvParser.kt:129-131` has two consecutive `channelCount++`
> statements inside `if (qName == "channel")`.

## 2. Verification result

F4 is **not reproducible at HEAD**: the parser already increments the counter
exactly once per `<channel>` start tag.

- `core/src/main/java/com/iptvplayer/core/data/parser/XmltvParser.kt:128-132`:

  ```kotlin
  override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
      if (qName == "channel") {
          channelCount++
          return
      }
  ```

- `grep -rn "channelCount++" core/src/main/java/com/iptvplayer/core/data/parser/XmltvParser.kt`
  returns only line 130.
- The same single increment is present in `75c0ee0`, `1dbef01` and `d1517bd`.
- The existing test `emits programmes inside the window and counts the rest as
  skipped` asserts `stats.channels == 2` for a document with two `<channel>`
  elements and passes.

No production change to `XmltvParser.kt` was therefore required, and no
failing (RED) test can be written for a double increment that does not exist.
Rather than fabricate RED evidence, this follow-up locks the correct behaviour
with a dedicated regression test.

## 3. Regression test added

`core/src/test/java/com/iptvplayer/core/data/parser/XmltvParserTest.kt`:
`counts each channel element exactly once` parses a guide with three
`<channel>` elements (including one with a nested `<icon/>`) and one
`<programme>`, and asserts `stats.channels == 3`, `stats.programmes == 1` and
`programmes.size == 1`. A double increment would report 6 and fail.

### GREEN evidence (test run against unchanged parser)

```bash
./gradlew :core:testDebugUnitTest --tests '*XmltvParserTest*' --offline
```

Result: **BUILD SUCCESSFUL in 3s**, `tests="13" skipped="0" failures="0" errors="0"`
(this includes the new test; the underlying count was already correct).

## 4. Full suite verification

```bash
./gradlew testDebugUnitTest --offline
```

Result: **BUILD SUCCESSFUL in 1m**, 77 tasks.

| Module | Test classes | Tests | Failures | Errors | Skipped |
|--------|-------------:|------:|---------:|-------:|--------:|
| `:app` | 13 | 41 | 0 | 0 | 0 |
| `:core` | 96 | 460 | 0 | 0 | 0 |
| **Total** | **109** | **501** | **0** | **0** | **0** |

This is Milestone 4's 500 tests plus the one new regression test. No production
source, public API, schema, backup format or playlist/EPG format was changed in
this follow-up; the only code change is the new unit test.
