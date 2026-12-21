# Phase 10 release verification

21 December 2026 · `codex/redesign-phase-10-settings` working tree on `a2b1c83`.
The [original baseline](ui-redesign-baseline.md) used `6056454`. Phase 9
at `a2b1c83` is the previous implementation and the code rollback point.
Keep a copy of private data before testing a downgrade.

**Hold release sign-off.** The initial API 26 run reported five failures and two
out-of-memory incidents. See the [compatibility rerun](#compatibility-rerun). Both ABI
splits exceeded the size threshold. Local 100 MB opens stayed under a
second but were slower than both controls. Scrolling missed the late-frame
target in the full matrix. The build is an unsigned candidate.
Only temporary test copies were signed with the Android debug key.

## Coverage

- Locked Cargo tests passed 86 cases. All-target Clippy passed with warnings
  denied. The rerun of the JVM debug suite passed 39 cases. Lint reported
  zero errors, 280 debug warnings and 273 release warnings. The offline
  notice inventory check passed.
- The API 37 ARM64 debug runner reported 315 tests and zero failures
  in 467.974 s. This count includes the Reader benchmark's assumption
  skip without a mode argument. Separate optimized runs covered 28 fixtures,
  provider, interaction and persistence tests plus 16 file, search and
  safety tests. Coverage includes a stalled provider, interrupted publication,
  retention of the last good draft, Retry, stale results, save conflicts,
  byte comparisons and five-tab recovery.
- API 35 ARM64 (Google APIs AE3A.240806.043/12960925, 4 KiB pages,
  192 MiB heap limit) reported 315 tests in 380.737 s with the same
  benchmark assumption skip and zero failures. Neither API 35 nor 37
  reported an app crash, ANR or fatal JNI diagnostic in the suite logs.
- The 360 dp compact-phone probe used two similarly named modified Markdown
  tabs, a backward selection, mixed endings, emoji, combining text, Hindi,
  Malayalam, Arabic and Hebrew. At 100%, 150% and 200% font size in Light,
  Dark and AMOLED with animations disabled, all 18 combinations retained
  the selection, Mixed indicator and nonzero editor height with Gboard
  open or closed. See the [200% capture with two rows](phase-10/compact.png).
  This was a temporary UI probe, not a linguistic review of shaping or bidi.
- Four wide-layout Settings checks passed at 200%, covering preview, search,
  About and notices. Query to results pre-draw p95 was 32 ms in the normal
  phone suite and 70 ms wide, 40 edits per run. Both meet the 100 ms target.
  Normal debug also measured 22 ms on API 35 and 19 ms in the API 26
  shard. The test times text assignment through pre-draw, excluding IME
  latency. Inspection of the Settings index found no document load,
  provider query or WebView initialization on that path.
- With the minified ARM64 split on API 37, typing “Orchid”, hiding Gboard
  and force-stopping and restarting the process restored the text, unsaved
  state and cursor at column 7. See the [recovery capture](phase-10/recovery.png).
- The same edit and restart walkthrough passed on API 26 with the ARM64
  split and API 35 with the universal minified build. On all three devices,
  Settings search → About → Third-party licenses found Ropey 1.6.1 and
  opened its 1,057-character MIT text. API 35 and 37 had no active default
  network. The API 26 shell lacked permission to disable Wi-Fi. That run
  verifies the packaged notice, without establishing network isolation.
- The synthetic Orchid.md fixture still has 28 lines, a final newline,
  eight trail matches and two on lines 4–6. There is no original gallery
  asset in the checkout. The offline CLI tests compare copied strings
  and send synthetic intents. No setup script was run.

### Editor walkthrough and upgrades

- In the API 37 debug build, tapping the Gboard suggestion for “helo”
  produced “hello” and a trailing space. The accessory Undo restored
  “helo” and column 5. With TalkBack enabled, the focus rectangle appeared
  on the editor. Additional typing survived a cold restart with the cursor
  at column 11 and the unsaved recovery message visible. The headless
  emulator did not verify spoken output.
- Ctrl+F, F3 and Escape located “review” and left six characters selected.
  The selection survived entering Android split screen, hiding Gboard
  and resizing the split. The floating keyboard initially overlapped the
  status area. Moving it exposed the status and Find controls. In
  [landscape](phase-10/landscape.png), compact Find showed the match and
  query above Gboard. The first probe had opened grouped results before
  checking the keyboard. That action explicitly hides it in
  [SearchResults.show](../app/src/main/java/xyz/kalalokia/texto/ui/SearchResults.kt#L114).
  The corrected probe checked compact Find.
- Seeded Phase 0 with explicit wrap on, strip off, Light theme and
  Undo/Ctrl/Tab key order. Typed an unsaved note, upgraded in place to
  the Phase 10 candidate, rolled back to Phase 9, then reinstalled the
  candidate. All four launches were cold. The four stored choices, exact
  draft payload, modified flag and visible text survived every transition.
  This covers one synthetic upgrade and rollback path.

### API 26 compatibility

The disposable ARM64 Google APIs image OSR1.180418.028.A3/10734686
reported a 48 MiB heap growth limit. The single-process debug suite ran
out of memory during `protectedSourceRequiresDifferentDestinationAndKeepsUndo`.
That case passed in a fresh shard. Six shards selected 277 tests in all,
including the Reader benchmark assumption skip. Five assertions failed.
Shard index 4 also crashed. Its full 47-case repeat completed with the
same two assertion failures and no crash. Rerunning without the 5 MiB
case gave the same two failures in 46 cases. The boundary test and a
following restart test passed in isolation. To repeat a shard, add
`-e numShards 6 -e shardIndex 4` to the normal instrumentation command.

| Initial issue | Evidence before fixes |
| --- | --- |
| Reader memory | The shard crash followed [opening and immediately closing a 5 MiB article](../app/src/androidTest/java/xyz/kalalokia/texto/ReleaseReadinessTest.kt#L240). The background worker ran out of memory allocating about 20 MiB in [generateHtml](../app/src/main/java/xyz/kalalokia/texto/markdown/MarkdownHtmlRenderer.kt#L195). Profile peak HTML construction and cancellation on small heaps. A short Phase 0 run including the same boundary probe did not reproduce this crash. |
| Offline diagrams | WebView 58.0.3029.125 rejected the bundled Mermaid script at line 6 with “Unexpected token ?”. The [SVG and local error check](../app/src/androidTest/java/xyz/kalalokia/texto/ReleaseReadinessTest.kt#L88) failed on the candidate and Phase 0 with identical bundle hashes. Check the oldest supported WebView and define a compatible fallback. |
| Fullscreen | The [status bar visibility assertion](../app/src/androidTest/java/xyz/kalalokia/texto/EditorSettingsInstrumentedTest.kt#L210) repeatedly observed a visible status bar after enabling Fullscreen, including after dismissal of the system tutorial. Check legacy insets and system bar flags before sign-off. |
| Extra keys | [Shallow IME layout](../app/src/androidTest/java/xyz/kalalokia/texto/ExtraKeysTest.kt#L346) and [wrench visibility](../app/src/androidTest/java/xyz/kalalokia/texto/ExtraKeysTest.kt#L396) failed with the hardware-keyboard display setting both on and off. With the real software keyboard visible, the wrench replaced the top row in portrait and [shared the row in landscape](phase-10/api26-tools.png). Verify synthetic inset delivery and initial layout timing on API 26. |
| Code copy test | The [tap coordinates](../app/src/androidTest/java/xyz/kalalokia/texto/MarkdownReaderInstrumentedTest.kt#L147) were null on WebView 58. A temporary test-only probe using bounding rectangle left/top instead of x/y passed the unchanged clipboard and WebView security checks. The original test still failed. |

### Compatibility rerun

- API 26 ARM64, stock WebView 58 and unchanged 48 MiB heap limit.
  The final unsharded debug run reported **279 cases, zero failures**
  in 137.734 s. One opt-in Reader benchmark was skipped by assumption.
  The captured log had no fatal exception or out-of-memory error.
  Running the benchmark separately with `-e readerPerf cycles` passed
  all 20 reopen and theme-change cycles. Java heap was 2,178 KiB warm,
  2,199 at cycle 20 and 1,678 after destruction. Process PSS was
  74,425, 86,606 and 68,049 KiB respectively. The tracked WebView
  count fell to zero after 32 seconds idle. The one cached page was
  released after activity destruction.
- API 35 ARM64 reported one failure in 316 cases. The giant-line
  scrubber test began a hold while keyboard activity could resize
  the view and cancel the gesture. It failed three isolated repeats.
  After switching the fixture to View mode and waiting for pre-draw,
  all four syntax viewport tests passed three consecutive times on
  each of API 35 and 26. This test-only adjustment followed both full
  runs. The new 5 MiB article test passed separately on API 35.
- API 37 ARM64 passed 62 focused checks across extra keys, settings,
  Markdown Reader and release readiness. All 40 JVM tests, notice
  verification and release assembly passed. Debug and release lint
  each reported zero errors and 280 warnings.

The editor now removes the repeating cursor callback on detach and
restarts it on reattachment when focused and editable. The regression
checks that closing the activity leaves no callback queued. This prevents
a focused view from retaining a destroyed activity through its handler.
The original allocation failure occurred during key creation. No heap
dump established that the cursor was the only retained reference.

Reader checks cancellation after native conversion, sizes its HTML buffer
once and trims only the template. The boundary test closes three immediate
opens and still rejects one byte over the limit. A JVM test checks that
building a 5 MiB page preserves whitespace in code.

The first unsharded API 26 run completed 278 cases in 159.361 s.
A second run with an additional render-to-completion check had one
timeout in 279 cases. Its synthetic 5 MiB input was one Markdown
paragraph of 5,120 long words. WebView 58 was still laying it out
at the eight-second test deadline. A diagnostic repeat reached 100%
and enabled Find in a 25.447 s test, with a reported content height
of 3,594,319. That remains a slow case. The permanent load test uses
5,120 separate paragraphs of the same total byte length, waits up to
30 seconds for Find and page content, and checks the source length on
return. It passed alone in 2.881 s. The immediate-close test retains
the single-paragraph fixture. These are harness durations under
concurrent emulator load, not controlled startup measurements.

Fullscreen also applies the legacy window flag below API 30. Keyboard
tests deliver synthetic IME insets directly to the production listener
so older platform conversions cannot discard the IME type. The code
copy test uses rectangle left and top coordinates. WebView 58 rendered
a flowchart with working zoom controls beside a local error with
expandable source. The [bundle preparation script](../tools/prepare-mermaid.py)
targets Chrome 58 from the same pinned Mermaid release. This checks the
exercised diagrams only.

The following package and timing tables describe the original candidate.
After these fixes the unsigned APKs were 5,795,214 bytes (ARM64),
6,011,723 (x86_64) and 8,633,240 (universal), each 744 bytes larger.

## Package checks

Rebuilt normal debug → release and release → normal debug with separate
Gradle invocations and `--rerun-tasks`. The APKs matched byte for byte
across orders. The third build used `-PoptimizedRust=true` for the
universal debug harness and both debug splits. Release used R8 and
resource shrinking throughout.

| Unsigned release | Phase 0 bytes | Phase 9 bytes | Phase 10 bytes | Change from Phase 0 | Change from Phase 9 |
| --- | ---: | ---: | ---: | ---: | ---: |
| arm64-v8a | 5,365,853 | 5,723,698 | 5,794,470 | +7.99% | +1.24% |
| x86_64 | 5,565,930 | 5,940,207 | 6,010,979 | +8.00% | +1.19% |
| Universal | 8,023,607 | 8,561,724 | 8,632,496 | +7.59% | +0.83% |

**Both splits exceed the 5% cumulative investigation threshold.** On ARM64,
the native library grew by 156,024 bytes since Phase 0, compressed DEX by
139,847 and the resource table by 83,112. Phase 10 added 70,772 bytes
per split, including 34,775 compressed bytes of notices, 18,607 of DEX
and 18,200 of resources, offset slightly by other ZIP changes. The Rust
libraries are unchanged from Phase 9. Review DEX, resource and native
size together before accepting the higher budget.

All 24 candidate library copies across those 18 APKs matched the requested
Cargo output after NDK `llvm-strip --strip-unneeded`. All 67 native methods
matched the exported JNI names using `llvm-nm -D --defined-only`.
Every LOAD segment had at least 16 KiB alignment per `llvm-readelf -lW`.
All APKs passed `zipalign -c -P 16 4`. All three locally signed release
copies passed `apksigner verify`. Normal debug Rust was restored
after benchmarking and checked again in all three debug APKs.

| ABI | Normal debug SHA-256 prefix | Optimized debug and release prefix | Release library bytes |
| --- | --- | --- | ---: |
| arm64-v8a | `614021721cc37b83` | `0573f678920e4bf7` | 2,607,080 |
| x86_64 | `30a64d6ff8678299` | `ce79d47aa5e5d631` | 2,823,592 |

## Measurement conditions

The [baseline procedure](ui-redesign-baseline.md#repeating-this-run) used
a disposable headless Pixel 9a, API 37 ARM64, 16 KiB pages, 1080 × 2424
at 420 dpi and 60 Hz. This run used the same AVD profile and serial
`emulator-5576`, with snapshots disabled. The build changed from A2/16418371
to CE2A.260420.051.A3/16571990 and Gboard from 18.6.3 to 17.2.2.
The host used macOS arm64, JDK 25.0.4.1, Gradle 9.3.1, Rust 1.100.0,
cargo-ndk 4.1.2 and NDK 28.2.13676358. Local caches were warm. Files use
decimal MB, memory uses binary MiB. The timing APKs use debug Android
code with verified release Rust. Results are emulator measurements.

Unless noted, cells give median (minimum–maximum) milliseconds over runs
1–5 after warm-up 0. Percentiles refer to individual events within each
run. Timings end at app callbacks, before display presentation or any
guarantee that syntax coloring is complete.

### Local files and search

The table compares local open to the first matching draw
and explicit save to a clean revision. The test inserts a leading character
and compares every saved byte outside the timer.

| MB | Phase 0 open | Phase 10 open | Phase 0 save | Phase 10 save |
| ---: | ---: | ---: | ---: | ---: |
| 1 | 13 | 17 (11–33) | 16 | 32 (29–38) |
| 10 | 16 | 16 (15–16) | 20 | 32 (31–35) |
| 50 | 32 | 32 (27–35) | 62 | 34 (33–52) |
| 100 | 41 | 53 (42–57) | 66 | 66 (50–69) |

| MB | Absent | EOF | Multiline | Prepare replacement | Publish, µs | Undo |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 1 (0–2) | 1 (0–3) | 0 (0–0) | 1 (1–1) | 3 (2–6) | 0 |
| 10 | 2 (2–16) | 2 (2–3) | 3 (2–8) | 2 (2–3) | 12 (10–50) | 0 |
| 50 | 11 (11–16) | 12 (11–15) | 12 (11–16) | 13 (11–17) | 71 (59–76) | 0 |
| 100 | 18 (18–19) | 18 (18–19) | 18 (18–19) | 19 (19–19) | 125 (117–137) | 0 |

Phase 0 at 100 MB measured 21, 21 and 19 ms for the same three searches,
20 ms for the old Replace All and below 1 ms for undo. The new harness
times private preparation with examples and publication separately.
Neither includes user confirmation time. Zero means below timer precision.
Find UI to EOF including debounce went from 146 to 161 ms (157–170).
The first 100 MB open median met the absolute one-second target but
exceeded the relative regression budget.

### Input, startup and recovery

Each input row uses 100 events after warm-up. The first two p95 results
meet the two-period target of 33.33 ms. Tab selection starts in the tab
manager. Swipe timing starts at release.

| Action | Phase 0 median / p95 | Phase 10 median (range) | p95 | Above 33.33 ms |
| --- | ---: | ---: | ---: | ---: |
| Type | 12.24 / 20.76 | 13.28 (5.80–29.50) | 25.21 | 0 |
| Move caret | 13.69 / 17.38 | 12.76 (1.80–49.65) | 25.22 | 2 |
| Select tab | 16.28 / 22.11 | 19.43 (4.33–41.76) | 30.40 | 2 |
| Swipe release | — | 18.39 (6.95–38.14) | 30.68 | 4 |

| Operation | Phase 0 | Phase 10 |
| --- | ---: | ---: |
| Process-cold launch | 639 | 693 (647–729) |
| Active note first draw | 370 | 372 (361–490) |
| Both tabs drawn | 528 | 501 (442–543) |
| Launch total PSS, KiB | 60,191 | 60,748 (60,462–61,037) |
| Native heap PSS, KiB | 11,984 | 12,416 (12,304–12,608) |
| Total RSS, KiB | 174,112 | 190,160 (189,872–190,592) |

All six empty launches reported COLD. Memory comes from dumpsys one second
after launch. Recovery starts at ActivityScenario launch after writing
the fixtures, excluding process startup. The six-byte active note drew
before the inactive 100 MB draft in all six processes. Interrupted
publication is a separate correctness check.

### 100 MB navigation and scrolling

Five measured processes per series ran unwrapped first, then wrapped.
Each jump, edit and revisit cell pools 25 measurements. The 750 ms wait
and draft drain for settled runs apply only before scrolling. Setting wrap
off may be a no-op. Each cell compares Phase 0 median → Phase 10 median
(range), in ms.

| Series | Wrap | Set wrap | Jump to line 500,000 | Edit at start | Revisit |
| --- | --- | ---: | ---: | ---: | ---: |
| Settled | Off | 12.89 → 16.51 (9.71–21.53) | 18.66 → 20.06 (7.53–46.06) | 15.13 → 17.79 (8.74–33.84) | 16.13 → 17.19 (12.41–31.05) |
| Settled | On | 43.38 → 39.01 (37.36–42.46) | 16.76 → 17.43 (12.26–32.06) | 16.98 → 17.21 (10.80–29.91) | 16.66 → 17.86 (11.54–42.98) |
| Mixed | Off | 13.16 → 15.85 (14.67–29.40) | 20.67 → 16.64 (9.30–29.16) | 15.29 → 17.42 (11.71–32.96) | 14.06 → 17.60 (9.40–26.42) |
| Mixed | On | 28.21 → 39.45 (35.61–49.74) | 16.82 → 18.87 (8.94–31.41) | 17.04 → 17.74 (6.74–29.69) | 16.74 → 16.37 (7.80–27.34) |

Each [recorded pass](phase-10/scroll.csv) contains 360 Choreographer
intervals. Late means over 25 ms, so one interval can span several missed
refreshes. Draw time uses independent Window FrameMetrics callbacks.
The table compares Phase 0 → Phase 10. Each p95 is the median of five
per-pass percentiles.

| Series | Wrap | Interval p95, ms | Late / 1,800 | Late rate | Worst, ms | Draw p95, ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Settled | Off | 16.67 → 16.67 | 15 → 74 | 0.83% → 4.11% | 250 → 50 | 2.21 → 2.19 |
| Settled | On | 16.67 → 16.67 | 20 → 44 | 1.11% → 2.44% | 250 → 33.33 | 0.48 → 1.42 |
| Mixed | Off | 16.67 → 33.33 | 42 → 114 | 2.33% → 6.33% | 300 → 50 | 2.05 → 3.85 |
| Mixed | On | 16.67 → 16.67 | 23 → 91 | 1.28% → 5.06% | 300 → 50 | 0.53 → 2.67 |

All four series exceeded the 2% limit. Mixed unwrapped also missed
the 17.5 ms interval p95 target. Each series had at least one run with
p95 of 33.33 ms. Worst stalls were shorter than Phase 0. VmHWM across
both modes fell from 602.1 to 420.36 MiB (418.34–425.08) settled and
from 602.2 to 419.78 MiB (418.44–420.25) mixed. The process high-water
mark includes shared resident pages and native memory.

### Trace and other interactions

A separate mixed run with atrace categories `gfx view dalvik am` recorded
33/360 late unwrapped and 7/360 late wrapped, with draw p95 of 3.24 and
1.87 ms. Two interior trace windows illustrate where the main thread
spent time. The times are device-clock seconds. Each row counts actual
`Choreographer#doFrame` slices longer than 25 ms, independently of
scheduled callback intervals.

| Window | Long slices | Contained a postAndWait over 20 ms | Median such wait |
| --- | ---: | ---: | ---: |
| 916.5–922.0 | 23 | 23 | 26.23 ms |
| 924.9–930.0 | 12 | 12 | 26.44 ms |

For example, the slice starting at 926.038315 took 29.31 ms, including
28.76 ms in `postAndWait`. This points to waiting during rendering.
The trace does not assign the delay to a particular editor operation,
the graphics stack or the host. Repeat the Phase 6 canvas investigation
on hardware with frame presentation and scheduling traces.

- The optimized phone Settings probe measured 30 ms p95 for 40 edits.
- Alternating the width of the 500,000-line fixture between 1080 and 1920 px
  gave 15.04 ms (13.61–17.03) to layout readiness. Dispatch took
  91 µs (83–173).
- The tab manager with 20 tabs, 20 recents and a 100 MB file reached
  pre-draw in 19.01 ms (17.82–21.43). After a warm-up for each gesture,
  five scroll and five drag passes each had 16.67 ms interval p95 and
  zero intervals over 25 ms out of 1,800 per gesture. The warm-up drag
  had one late interval.
- The 12 optimized extra-key tests passed, including the 100 MB trim
  and oversized sort rejection. With two rows above Gboard, first wrench
  expansion took 12.82 ms and 100 repeated expansions took 15.88 ms
  (6.49–30.50), p95 19.88 ms. Key scrolling had p95 17.41 ms with one
  event above 33.33 ms. Typing and caret p95 were 18.86 and 18.75 ms.
  The two-row benchmark checks that button instances survive typing.

## Reader

The [Reader benchmark](reader-performance.md) predates the final Phase 9
cache fix. Its historical comparison is the optimized B run. The
Phase 10 column uses five fresh processes for each fixture after a warm-up.
For all 13 candidate invocations, including the cycle test, logs placed
WebView provider loading after the Reader request. The API 37 provider
was version 145.0.7632.218.

| First or cached opening | Phase 0 B | Phase 9 optimized B | Phase 10 |
| --- | ---: | ---: | ---: |
| Article controls | 82.6 | 20.7 | 18.60 (7.06–21.30) |
| Article page | 180.0 | 231.0 | 208 (192–219) |
| Reopen article page | 21.0 | 30.0 | 61 (61–68) |
| Diagram controls | 83.9 | 21.0 | 18.73 (3.94–29.71) |
| First SVG | 321.8 | 388.1 | 393.35 (377.81–410.06) |
| Reopen SVG | 83.8 | 38.6 | 29.56 (26.99–40.56) |

First controls met the 100 ms goal. Cold content and article reopen
remain above the original measurements. SVG time includes the page load
and polling. The cached diagram can reuse the previously rendered page.
The cycle test exercised 20 theme changes with a median page time of
118.5 ms (83–161).

## Control builds and repeats

Built isolated Git archives of Phase 0 and Phase 9. For Phase 0, the
file, interaction and syntax test sources came from `1fb0aa5` to include
the draw probes. Production code came from `6056454`. Native libraries
in each control matched its own Cargo release outputs. All comparisons
used the same AVD profile and optimized debug build settings. Each build
started with cleared synthetic app data. The control and repeat file runs use the open
and save method separately from the detached statistics and conversion
tests included in the first pass.

The first session ran Phase 10, Phase 0, Phase 9, then repeated Phase 10
mixed scrolling and article opens. A disconnect interrupted the second
20-cycle Reader probe before the idle check. The repeat cycle, input,
files, search, restore and launch measurements below used a fresh boot
of the same Pixel 9a image. The interrupted run is excluded.

### Reader controls

Article page times on the Phase 9 control were 236 ms (225–263) cold
and 79 ms (69–84) on reopen. The Phase 10 repeat took 232 ms (187–244)
and 67 ms (60–69). The article reopen slowdown against the historical
30 ms measurement also affected the Phase 9 control.

| Reader run | Warm PSS | PSS at cycle 20 | PSS after 32 s idle | Peak RSS |
| --- | ---: | ---: | ---: | ---: |
| Historical Phase 9 cleanup | 129.96 | 133.03 | 133.71 | 280.78 |
| Phase 10 | 134.79 | 137.19 | 155.13 | 302.69 |
| Phase 9 control | 133.86 | 136.68 | 154.95 | 302.27 |
| Phase 10 fresh boot | 123.95 | 126.39 | 129.77 | 303.88 |

All memory figures are MiB for the app process, excluding the separate
WebView renderer. Both completed Phase 10 probes tracked one WebView and
one cached page every five cycles, zero WebViews and one page at idle,
then neither after destruction. The high idle PSS also appeared in
the Phase 9 control. Peak RSS stayed within 10% of the historical
Phase 9 cleanup. These short checks cannot exclude longer-term leaks.

### Mixed scrolling controls

As a diagnostic, each build repeated one warm-up and one 360-interval pass
per wrap mode. Phase 0 recorded 5 late intervals unwrapped and 4 wrapped,
with worst gaps of 216.67 and 200 ms. Phase 9 recorded 0 and 3, and the
Phase 10 repeat recorded 0 and 0. All six interval p95 values were
16.67 ms. This short repeat did not reproduce the high miss rates.
Retain the full five-pass results for the release decision.

### Latency and memory controls

Numbers are medians in ms except where noted. The first two columns
are fresh measurements of older production code. The candidate columns
show the first pass and the repeat after the emulator restart.

| Operation | Phase 0 control | Phase 9 control | Phase 10 | Phase 10 repeat (range) |
| --- | ---: | ---: | ---: | ---: |
| Open 100 MB | 47 | 41 | 53 | 58 (44–60) |
| Save 100 MB | 66 | 50 | 66 | 69 (49–84) |
| Save 1 MB | 18 | 35 | 32 | 35 (32–38) |
| Save 10 MB | 17 | 34 | 32 | 35 (35–38) |
| Find UI, 100 MB | 145 | 143 | 161 | 149 (142–176) |
| Type | 12.75 | 12.44 | 13.28 | 13.26 (10.39–25.99) |
| Move caret | 12.91 | 14.10 | 12.76 | 14.11 (7.85–20.55) |
| Select tab | 16.26 | 16.11 | 19.43 | 15.64 (8.12–23.96) |
| Active draw | 362 | 405 | 372 | 409 (383–431) |
| Both tabs drawn | 419 | 472 | 501 | 529 (467–572) |
| Process-cold launch | 600 | 643 | 693 | 677 (646–700) |
| Launch PSS, KiB | 57,914 | 60,639 | 60,748 | 60,526 (60,423–60,626) |
| Native heap PSS, KiB | 11,968 | 12,416 | 12,416 | 12,560 (12,400–12,576) |
| Launch RSS, KiB | 187,184 | 189,968 | 190,160 | 195,440 (195,328–195,552) |

**Investigate open latency before release.** Both Phase 10 open medians
exceeded the 10% and 2 ms threshold against both controls. Profile the
file-worker handoff and first matching traversal separately. Saving small
files was slower than Phase 0 in both Phase 9 and Phase 10. The 100 MB
save was close to Phase 0 and slower than the Phase 9 control. Compare
actual write completion with the clean-state polling interval before
attributing these differences to I/O.

The first Find and tab selection slowdowns did not repeat. Launch was
within 10% of the published baseline and Phase 9, but slower than the
rebuilt Phase 0 control by more than 10%. Launch RSS on repeat exceeded
the historical value by 12.2%, with a much smaller increase relative
to both rebuilt controls. Recovery remained active-first. Full recovery
was near the historical result but slower than the rebuilt Phase 0 control.

## Release decision and remaining coverage

1. Track the [slow single-paragraph layout on WebView 58](#compatibility-rerun)
   separately from the original crashes and assertion failures.
2. Resolve or explicitly accept the [size growth](#package-checks),
   [latency differences](#latency-and-memory-controls) and
   [frame misses](#100-mb-navigation-and-scrolling). The controls and
   short repeat do not explain all differences.
3. Run x86_64 builds on a compatible host. This Apple Silicon SDK only
   provides ARM emulator engines. x86_64 packaging, exports and alignment
   passed, but runtime coverage is pending. Repeat frame and latency
   checks on physical 60/120 Hz devices. This pass does not verify
   touch-to-display latency, completed highlighting, real cloud providers,
   spoken TalkBack feedback, every manual checklist permutation or a
   production signing key.
