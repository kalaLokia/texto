# Performance measurements

Historical emulator runs show how to repeat the tests. Device performance and provider latency can differ.

## December 2026 baseline

Measured 18 December 2026 on production source `6056454f275df039c86a605af1009f9634436156` with test-only additions on `codex/redesign-phase-0`. The [verification guide](verification.md) also contains earlier measurements.

## Environment and controls

- Pixel 9a AVD, serial `emulator-5576`, booted read-only without snapshots, headless, unlocked, no Texto package initially. Android 17 API 37, build CE2A.260420.051.A2/16418371, arm64-v8a, 16 KiB pages, 1080 × 2424 at 420 dpi. Display service reported 60.000004 Hz. Gboard 18.6.3.1002251336. Hardware keyboard IME display initially off.
- Host macOS arm64, JDK 25.0.4, Gradle 9.3.1, Rust 1.100.0, cargo-ndk 4.1.2, NDK 28.2.13676358, SDK platform 35. Both Android Rust targets installed.
- Routine suite used normal debug. Timings used the universal debug APK built with `-PoptimizedRust=true`. Local cache files were freshly written, with no page-cache flush. Process restarts leave OS caches warm. Decimal MB for files, binary MiB for memory.
- Unless indicated, entries are median (minimum–maximum) in ms, dropping run 0 and measuring runs 1–5. No exclusion of slow samples. A zero at millisecond resolution is below the timer's useful precision.

## Local files and search

| MB | Open | Save | Absent | EOF | Multiline | Replace All | Undo |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 13 (10–17) | 16 (15–27) | 0 (0–2) | 1 (0–2) | 0 (0–1) | 0 (0–3) | 0 (0–0) |
| 10 | 16 (12–17) | 20 (18–40) | 2 (1–5) | 2 (2–4) | 2 (1–7) | 3 (2–8) | 0 (0–0) |
| 50 | 32 (22–76) | 62 (33–67) | 14 (10–16) | 11 (10–14) | 11 (10–12) | 11 (10–16) | 0 (0–0) |
| 100 | 41 (39–46) | 66 (49–69) | 21 (18–27) | 21 (17–25) | 19 (18–22) | 20 (19–27) | 0 (0–0) |

Open ends at the first draw callback with the requested URI. Save inserts one leading character, polls for a clean revision and verifies every output byte outside the timer. Lines contain 999 ASCII characters and LF. Search adds one target per MB and an eight-byte EOF marker. Direct JNI calls include assertions. **Find UI to EOF took 146 (142–160) ms** including debounce on 100 MB. The local open median passed the one-second target. Provider latency and completed highlighting are separate.

## Input and switching

| Operation | Median (range), ms | p95, ms | Events above 33.33 ms |
| --- | ---: | ---: | ---: |
| Commit one character | 12.24 (3.22–27.09) | 20.76 | 0/100 |
| Move caret one position | 13.69 (7.82–21.90) | 17.38 | 0/100 |
| Select next of five tabs | 16.28 (4.68–23.34) | 22.11 | 0/100 |

`InteractionPerformanceTest` discards one event per operation, then times 100 serial events. It calls the editor input connection directly on a short note and cycles five resident tabs through the tab manager. Timing starts at dispatch and ends in a posted callback after the first draw traversal with matching cursor or tab/document identity. The p95 uses the 95th sorted sample. Typing and caret passed the two-period target. Keyboard processing, touch routing and display presentation are outside this timer.

## Navigation and scroll

The syntax fixture has 500,000 Rust lines of 200 ASCII bytes including LF. Each process runs unwrapped then wrapped. Settled waits 750 ms and drains draft work before scrolling. Mixed skips that wait. This distinction applies to scrolling, so differences in earlier navigation do not measure the effect of that wait.

| Series | Wrap | Set wrap state | Jump to 500,000 | Edit at start | Revisit |
| --- | --- | ---: | ---: | ---: | ---: |
| Settled | Off | 12.89 (7.84–15.02) | 18.66 (15.91–22.78) | 15.13 (10.73–32.51) | 16.13 (9.95–22.17) |
| Settled | On | 43.38 (24.93–44.83) | 16.76 (14.49–19.06) | 16.98 (14.47–19.63) | 16.66 (14.10–19.28) |
| Mixed | Off | 13.16 (7.64–16.73) | 20.67 (16.83–23.74) | 15.29 (5.10–30.24) | 14.06 (7.75–24.54) |
| Mixed | On | 28.21 (25.32–41.26) | 16.82 (14.22–17.90) | 17.04 (14.42–21.71) | 16.74 (11.91–19.25) |

Five measured processes per series after a warm-up process. Wrap state is assigned once per mode per process, including a possible no-op for off. Other navigation cells pool 25 events each after discarding the first inner repetition in each process. A language reset precedes the far jump. Timing ends after the draw traversal, before any guarantee of final syntax colors.

| Series | Wrap | Interval p95 | Over 25 ms | Worst interval | Draw duration p95 |
| --- | --- | ---: | ---: | ---: | ---: |
| Settled | Off | 16.67 (16.67–16.67) | 15/1,800 (0.83%) | 250.00 | 2.21 (1.86–2.59) |
| Settled | On | 16.67 (16.67–16.67) | 20/1,800 (1.11%) | 250.00 | 0.48 (0.47–0.52) |
| Mixed | Off | 16.67 (16.67–33.33) | 42/1,800 (2.33%) | 300.00 | 2.05 (1.58–6.53) |
| Mixed | On | 16.67 (16.67–16.67) | 23/1,800 (1.28%) | 300.00 | 0.53 (0.43–0.57) |

[Per-run measurements](benchmarks/ui-redesign-scroll.csv) include warm-up 0. Each pass scrolls three lines per Choreographer callback for 360 intervals. The p95 columns summarize five per-pass percentiles. Window FrameMetrics measures drawing independently. Counts represent long intervals, which can span multiple missed refreshes.

**Phase 6 follow-up.** Mixed unwrapped run 4 missed both the 17.50 ms p95 and <2% late targets with 33.33 ms and 20/360 (5.56%). Run 5 returned to 16.67 ms and 7/360. Keep the outlier. Investigate the recurrent long gaps across all modes, repeat on physical hardware and compare future changes against both the distribution and worst stalls.

Process peak RSS through both scroll modes from /proc/self/status VmHWM was 602.1 (601.3–602.7) MiB settled and 602.2 (601.0–602.9) MiB mixed. This includes native allocations and shared resident pages. It is a process high-water mark, repeated on both rows of each process in the CSV.

### Trace evidence

A separate mixed atrace repeat recorded 3/360 late intervals per mode. Zero-based indices were 42, 149 and 256 unwrapped (233.33 ms each), then 44, 150 and 257 wrapped (250.00, 233.33 and 233.33 ms). The excerpt below pairs adjacent app main-thread Choreographer#doFrame slices. Trace timestamps use the device clock in seconds. Gaps use actual slice starts, which differ slightly from scheduled vsync intervals.

| Start | Next start | Gap, ms | First slice, ms | Next slice, ms |
| ---: | ---: | ---: | ---: | ---: |
| 441.018828 | 441.252648 | 233.82 | 2.507 | 2.182 |
| 443.019109 | 443.252874 | 233.77 | 2.063 | 2.033 |
| 445.019295 | 445.258182 | 238.89 | 2.775 | 2.126 |
| 449.102242 | 449.352600 | 250.36 | 0.542 | 0.672 |
| 451.102167 | 451.346623 | 244.46 | 0.677 | 0.970 |
| 453.102362 | 453.349704 | 247.34 | 0.533 | 0.782 |

The gaps recur roughly every two seconds between short callbacks. This trace cannot attribute them to the app, emulator or host. Phase 6 should compare scheduling and vsync delivery on hardware before drawing conclusions.

## Launch and recovery

| Operation | Median (range), ms |
| --- | ---: |
| Empty cold process, Activity Manager TotalTime | 639 (624–653) |
| First draw with active six-byte note | 370 (336–379) |
| First draw with both tabs present | 528 (433–633) |

All six empty launches reported COLD. One second after launch, dumpsys meminfo reported total PSS 60,191 (59,983–60,390) KiB, native heap PSS 11,984 (11,872–12,128) KiB and total RSS 174,112 (174,000–174,528) KiB across the five measured processes.

Recovery starts at ActivityScenario launch in a fresh instrumentation process after writing local drafts. The active note was second in stored order, behind a 100 MB inactive draft. The active draw preceded the two-tab draw in all five measured runs. These times exclude process initialization. The earlier post-launch polling probe observed active and complete restore only 0–1 ms apart, which motivated the draw probe.

## APK footprint

| APK | Optimized debug bytes | Unsigned release bytes |
| --- | ---: | ---: |
| arm64-v8a | 13,248,250 | 5,365,853 |
| x86_64 | 14,411,103 | 5,565,930 |
| Universal | 19,932,588 | 8,023,607 |

All eight packaged copies of `libeditor_core.so` matched the corresponding Cargo `release` output byte for byte after NDK `llvm-strip --strip-unneeded`. ARM64 was 2,451,056 bytes (SHA-256 prefix `206456fbcf7be680`), x86_64 was 2,651,136 (`1f203232f7202b75`). Compare unsigned splits individually for the 5% growth threshold.

## Repeating this run

Follow the [routine checks](verification.md#routine-checks) on a disposable emulator. Instrumentation removes private drafts. Rebuild with the [optimized command](verification.md#large-file-benchmarks) and reinstall both APKs. Verify the serial and profile again. Capture logcat continuously from a second shell to avoid losing early samples.

```sh
adb -s "${ANDROID_SERIAL:?}" logcat -T 1 -s TextoBench SearchBench SyntaxBench InteractionBench
```

Run the matrix in separate invocations to isolate syntax memory. Check each runner summary. The last loop measures process-cold launch after the synthetic drafts have been cleared. Confirm each launch reports COLD.

```sh
pkg=xyz.kalalokia.texto
runner=$pkg.test/androidx.test.runner.AndroidJUnitRunner
run_texto_bench() {
    adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e largeFiles true \
        -e mixed "${2:-false}" -e class "$1" "$runner"
}
run_texto_bench "$pkg.RedesignFixtureTest,$pkg.ProviderIoTest,$pkg.InteractionPerformanceTest"
run_texto_bench "$pkg.FilePerformanceTest,$pkg.SearchPerformanceTest,$pkg.SearchSafetyTest"
for run in 0 1 2 3 4 5; do
    run_texto_bench "$pkg.FilePerformanceTest#startupPrioritizesActiveDraft"
    run_texto_bench "$pkg.SyntaxPerformanceTest" false
    run_texto_bench "$pkg.SyntaxPerformanceTest" true
done
for run in 0 1 2 3 4 5; do
    adb -s "$ANDROID_SERIAL" shell am start -S -W -n "$pkg/.ui.MainActivity"
    sleep 1
    adb -s "$ANDROID_SERIAL" shell dumpsys meminfo "$pkg"
done
```

The original recovery probe sampled after launch returned, which can hide the difference between active and complete recovery. Repeat recovery separately with the draw probe in this branch. For a diagnostic trace, bracket an extra mixed syntax run with `adb shell atrace --async_start -b 32768 gfx view dalvik am` and `adb shell atrace --async_stop > trace.txt` using the verified ANDROID_SERIAL. Exclude that pass from the baseline.

## December 2026 follow-up

21 December 2026 · `codex/redesign-phase-10-settings` working tree on `a2b1c83`.

## Measurement conditions

The [baseline procedure](#repeating-this-run) used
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

Each [recorded pass](benchmarks/phase-10-scroll.csv) contains 360 Choreographer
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

## Offline Markdown Reader

Measured 21 December 2026 on a disposable Pixel 9a emulator. The
[Phase 0 record](#december-2026-baseline) covered Reader behavior but had
no Reader timing or memory series. These comparisons rerun the original
production source at `6056454`, Phase 8 at `e860279`, and the Phase 9 working
tree based on `e860279`. The historical controls were built from isolated
Git archives with the benchmark added. No production source was changed
for measurement.

## Startup and diagram optimization

**The 100 ms header target passed on all 20 measured cold openings.**
The slowest measured first draw was under 31 ms. Back can cancel startup
before Chromium is created. Markdown preparation now runs concurrently
with the first traversal. WebView construction still occupies the UI
thread after that draw, so header timing alone cannot establish touch
latency throughout startup.

Medians in milliseconds, five runs after warm-up. Phase 8 was rebuilt
on the same emulator session as the optimized passes. Phase 0 B and the
original Phase 9 B are the historical repeats below. See the [opening
samples](benchmarks/reader-openings.csv) for individual values.

| Build | Article header | Reopen header | Article page | Reopen page | Diagram header | Cold SVG | Reopen SVG |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Phase 0 B | 82.6 | 13.8 | 180.0 | 21.0 | 83.9 | 321.8 | 83.8 |
| Phase 8 rerun | 120.1 | 9.0 | 220.0 | 29.0 | 117.3 | 363.2 | 97.8 |
| Phase 9 B before | 114.0 | 8.8 | 222.0 | 28.0 | 115.2 | 406.5 | 116.2 |
| Optimized A | 15.5 | 17.2 | 243.0 | 31.0 | 19.3 | 400.8 | 31.7 |
| Optimized B | 20.7 | 14.4 | 231.0 | 30.0 | 21.0 | 388.1 | 38.6 |

The Reader starts Mermaid at the end of the article markup and can
reattach one rendered diagram page for 15 seconds. Reuse requires the
same tab, native generation, revision, theme and reading preferences.
For this path the page counter ends at reattachment pre-draw because
there is no new page load. The SVG column still uses the DOM check.
The 300 ms reopen SVG median fell by 67–73% from Phase 9 B. The repeated
theme cycles include a fresh render and can be slower than this reopen.

**Full cold content remains over the original budget.** The repeat took
231 ms for the article and 388 ms for the SVG, 28% and 21% above Phase 0 B.
Those times were 5% and 7% above the same-session Phase 8 control. The
article page callback was 9–21 ms later than before optimization. The
cold diagram improvement was modest compared with the reopen improvement.
Keep cold page latency under investigation. The first experimental build
before overlapping preparation also showed high variability (278 ms article
and 572 ms SVG medians), so these emulator measurements should not be
extrapolated to hardware.

### Cleanup verification

Optimized A exposed one destroyed WebView still referenced by its timeout
callback at 32 seconds. Clearing that callback after execution released the
wrapper. The final [cleanup run](benchmarks/reader-memory.csv) recorded one WebView
and one cached page at every five-cycle checkpoint, zero WebViews and one
cached page at idle, and neither after activity destruction. No accumulating
pages were observed. Peak RSS was 280.78 MiB (+0.8% from Phase 0 B).
App PSS went from 129.96 MiB warm to 133.03 MiB after 20 cycles and
133.71 MiB idle. The theme page median was 134 ms (79–183), above the
original 104.5 ms repeat. Optimized A measured 126 ms. Theme re-render
latency remains a follow-up.

The combined Reader, Settings and release suite passed 37 tests before the
callback fix. Both targeted startup and diagram tests passed again after
it, as did the 20-cycle run, JVM tests and lint (280 warnings, zero errors).
The timing repeats precede the cleanup-only fix, which executes after the
15-second timeout.

## Before optimization

**The initial implementation missed the cold-control target.** Across the two Phase 9 passes,
19 of 20 measured cold openings exceeded 100 ms. All 20 cached openings
met the target. The corresponding Phase 0 cold openings had zero misses.
The article header medians were 113–114 ms in Phase 9, 114 ms in Phase 8
and 82–83 ms in Phase 0. The diagram medians show the same pattern. The
first draw preceded SVG observation in every measured diagram run.

The Phase 9 cold article page took 212 and 222 ms compared with 180 ms
in both Phase 0 passes (+18% and +23%). Phase 8 took 219 ms. The
slowdown against the original baseline exceeds the plan's 10% and 2 ms
investigation threshold and was already present in Phase 8. Cached
article medians were 25 and 28 ms. The difference against Phase 0
changed sign between passes. The 28 ms repeat exceeded Phase 8 by 5 ms.

The cold path in [MainActivity](../app/src/main/java/xyz/kalalokia/texto/ui/MainActivity.kt)
sets the header visible and synchronously constructs and configures the
WebView before returning to Android for a draw. A completed diagram is
not required for the toolbar. The measurements do not isolate the cost of
each startup step. This prompted the follow-up above.

**Initial diagram observations.** Phase 9 observed the
cold SVG at 406–408 ms versus 350 ms in Phase 8, and cached SVGs at
115–116 ms versus 87 ms. Both differences cross the investigation
threshold. A separate diagnostic omitted only the call to
`addDiagramZoom(el)` in a temporary Phase 9 build, then repeated with
the unchanged working tree. After one warm-up and five runs each, cold
SVG medians were 409.8 ms without zoom and 408.9 ms with it. Cached
medians were 101.5 and 108.1 ms. Removing the zoom controls did not
recover Phase 8 timings. The 30 ms polling interval limits precision,
especially for cached diagrams. The CSV labels these runs `nozoom`
and `zoom`. No production changes were made to address latency.

## Opening times

Milliseconds, median (minimum–maximum) over five measured process starts per fixture and build. Each process opens the same page twice. Run 0 is kept in the [raw timings](benchmarks/reader-openings.csv) and excluded from these tables. A and B are separate passes in opposite order.

### Orchid article

| Build | Cold controls | Cached controls | Cold page | Cached page | Cold misses |
| --- | ---: | ---: | ---: | ---: | ---: |
| Phase 0 A | 82.3 (74.0–83.5) | 13.2 (9.5–17.6) | 180.0 (158.0–197.0) | 28.0 (22.0–31.0) | 0/5 |
| Phase 9 A | 113.1 (95.7–119.6) | 10.5 (5.5–14.4) | 212.0 (204.0–229.0) | 25.0 (24.0–25.0) | 4/5 |
| Phase 8 | 114.4 (105.9–124.8) | 11.5 (8.8–12.7) | 219.0 (197.0–232.0) | 23.0 (19.0–30.0) | 5/5 |
| Phase 9 B | 114.0 (108.7–127.0) | 8.8 (6.7–16.8) | 222.0 (204.0–241.0) | 28.0 (24.0–34.0) | 5/5 |
| Phase 0 B | 82.6 (78.4–88.9) | 13.8 (8.9–19.6) | 180.0 (174.0–181.0) | 21.0 (19.0–25.0) | 0/5 |

### Orchid with an offline Mermaid diagram

| Build | Cold controls | Cached controls | Cold page | Cached page | Cold misses | Cold SVG | Cached SVG |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Phase 0 A | 81.3 (69.1–84.7) | 15.2 (7.7–17.2) | 308.0 (297.0–320.0) | 72.0 (70.0–75.0) | 0/5 | 318.4 (306.9–326.7) | 93.0 (72.2–97.1) |
| Phase 9 A | 110.2 (107.1–117.5) | 7.9 (5.4–18.2) | 366.0 (342.0–381.0) | 77.0 (72.0–78.0) | 5/5 | 407.5 (379.5–411.7) | 114.5 (104.7–211.0) |
| Phase 8 | 115.6 (91.4–116.7) | 10.8 (5.5–18.1) | 339.0 (327.0–376.0) | 72.0 (65.0–77.0) | 4/5 | 350.1 (328.9–382.9) | 86.6 (80.7–91.6) |
| Phase 9 B | 115.2 (100.0–134.9) | 8.3 (7.1–10.0) | 370.0 (355.0–399.0) | 72.0 (71.0–84.0) | 5/5 | 406.5 (386.4–444.6) | 116.2 (104.1–194.0) |
| Phase 0 B | 83.9 (82.7–89.1) | 10.9 (7.1–16.2) | 313.0 (310.0–317.0) | 72.0 (69.0–83.0) | 0/5 | 321.8 (319.3–327.3) | 83.8 (83.2–87.3) |

## Repeated openings, theme changes and cleanup

Each build starts a fresh process, opens the diagram page cold and cached, then performs 20 open → change theme → close cycles. Each theme change waits for a new page and SVG before closing. Theme times below cover the page callback. Memory figures are MiB from the app process. [Raw memory samples](benchmarks/reader-memory.csv) include Java and native allocations, live weak references and RSS high-water marks.

| Build | Theme ms | Editor PSS | Warm PSS | Cycle 5 | Cycle 10 | Cycle 15 | Cycle 20 | Idle PSS | Destroyed PSS | Peak RSS |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Phase 0 A | 107.5 (94.0–180.0) | 73.77 | 126.37 | 128.42 | 128.56 | 128.71 | 128.98 | 128.85 | 128.97 | — |
| Phase 9 A | 91.5 (75.0–127.0) | 78.43 | 130.67 | 132.47 | 132.74 | 132.91 | 133.11 | 133.02 | 133.39 | — |
| Phase 8 | 114.5 (91.0–150.0) | 78.51 | 130.49 | 132.66 | 132.74 | 132.96 | 132.99 | 132.77 | 132.88 | 283.06 |
| Phase 9 B | 116.0 (80.0–156.0) | 78.46 | 130.51 | 132.37 | 132.94 | 133.01 | 133.25 | 133.07 | 133.39 | 283.0 |
| Phase 0 B | 104.5 (82.0–126.0) | 73.79 | 126.72 | 128.93 | 128.96 | 129.31 | 129.37 | 129.29 | 129.55 | 278.58 |

**No accumulating pages were observed.** Across all five runs, the warm and
five-cycle checkpoints showed two reachable WebView wrappers and one cached
page. After 32 seconds idle, no sampled WebViews remained, the activity's
WebView field was null and one cached page remained. Activity destruction
cleared the last page. Process memory stayed above its editor-only level.

Phase 9 PSS grew 2.45 and 2.73 MiB from warm to cycle 20, including 0.64
and 0.88 MiB from cycle 5 onward. Combined Java and native allocations
increased by less than 0.2 MiB from warm to cycle 20 in each pass. Peak
RSS during the repeat was 283.0 MiB, 1.6% above Phase 0 and essentially
equal to Phase 8, within the 10% investigation threshold. The first pair
of runs recorded checkpoint PSS only. Builds for the next run were
prepared on the host during some idle waits.

All 65 main benchmark processes had a null Reader WebView in the editor.
In every PID, WebViewFactory logged provider loading only after the
Reader opening marker. Both LatestTask tests passed and the Phase 9
Reader suite passed the tab-switch regression.

## How to interpret these measurements

- Follow the [verification commands](verification.md#phase-9-offline-reader).
  The AVD ran headless, read-only, without snapshots, Android 17 API 37
  build CE2A.260420.051.A2/16418371, ARM64, WebView 157.0.8103.50.
  All builds used the universal debug APK with optimized Rust. After
  NDK 28.2 `llvm-strip --strip-unneeded`, both packaged ABIs matched
  their Cargo release libraries. ARM64 SHA-256 prefixes were
  `206456fbcf7be680` (Phase 0) and `0573f678920e4bf7` (8 and 9).
- Order was Phase 0 A, Phase 9 A, Phase 8, Phase 9 B, Phase 0 B. The
  second series added the process RSS high-water mark and narrowed a
  library-name diagnostic to exclude Android's preloaded WebView loader
  and platform support libraries. Timing boundaries stayed the same.
  This is a single emulator with warm OS caches, not physical-device
  latency or a guarantee about every launch.
- [ReaderPerformanceTest](../app/src/androidTest/java/xyz/kalalokia/texto/ReaderPerformanceTest.kt)
  uses the 28-line synthetic Orchid article from Phase 0. The diagram
  variant appends one Mermaid flowchart with two nodes. Cold means the
  first Reader request after the editor and draft restoration settle in
  a fresh process. Cached means reopening 300 ms after close with the same
  rendered HTML object. A cached HTML hit can still require a new WebView.
- Controls measure elapsed time from calling open to the first draw
  traversal with enabled, visible return and theme controls. This is a
  proxy for toolbar readiness. It excludes touch dispatch, compositor
  presentation, and page-dependent Find and Contents. Page time uses the
  app's millisecond timer ending at WebView `onPageFinished`. SVG time is
  the first successful DOM observation after that callback, with polling
  up to 30 ms apart. It is an upper bound on SVG availability and includes
  the page timer interval. Do not add the two times.
- Memory sampling requests GC twice and waits 200 ms each time. PSS is
  proportional set size from `Debug.getPss()`. Peak RSS is the kernel
  process high-water mark from `/proc/self/status`. These include shared
  pages differently and exclude the separate sandboxed renderer process.
  Weak references track distinct WebViews and cached page objects seen
  after completion. They cannot prove absence of leaks in native code.
- The Reader uses one [LatestTask](../app/src/main/java/xyz/kalalokia/texto/core/LatestTask.kt)
  worker with a one-slot queue. Its regression test blocks an active task,
  submits 100 replacements and checks that only the last pending job runs
  and publishes. Reader instrumentation separately checks that a tab change
  or close invalidates an in-flight result.

## Size and packaging

The Android Gradle plugin stays at 8.13.2. Its optimized resource shrinker is experimental and enabled for minified builds. No runtime dependency was added. Compare unsigned APKs with the recorded Phase 0 sizes. Do not use the test signature as a production signature.

| APK | Phase 0 bytes | Merged baseline bytes | Candidate bytes | Change from Phase 0 |
| --- | ---: | ---: | ---: | ---: |
| ARM64 | 5,365,853 | 5,848,790 | 5,439,098 | +1.37% |
| x86_64 | 5,565,930 | 6,066,035 | 5,656,343 | +1.62% |
| Universal | 8,023,607 | 8,687,552 | 8,277,860 | +3.17% |

All three fit the 5% cumulative growth budget. Verified ZIP alignment on nine APKs, signed device variants with apksigner, both native release profiles against merged libraries, packaged libraries against stripped outputs and 67 JNI exports per ABI. x86_64 execution remains untested.

The ARM64 device APK used in the physical pass is 5,447,354 bytes. SHA-256 is `940d987a33742f6bd3e9aa1594768adc4613a9f5acab07e7531aba49e348f4e4`.

The clean rebuild of the isolated APK for the final review has SHA-256 `a30410a18123c6ebc7c498e78df2173ce5fac02357763ed2fd80479de9149844`. The regular ARM64 release signed with the local debug key also passed a cold launch on Android 15. The capture tool checks the launched activity and rejects warm launches on systems that report launch state.

## Pixel 9a · Android 17 · 28 December 2026

The first build (`321cf566`) ran alongside the original debug installation. Files were synthetic copies opened through the Downloads picker. No all-files permission or personal file was needed. Measurements are specific to this phone.

| Check | Result |
| --- | --- |
| Process starts | First launch 475 ms. Five subsequent force-stop launches measured 164, 144, 152, 148 and 164 ms via Android TotalTime, median 152 ms. |
| 100 MB log at 60 Hz | 283, 290, 286, 283 and 290 frames. All 1,432 marked on time. |
| 100 MB log at 120 Hz | 546, 551, 556, 558 and 544 frames. All 2,755 marked on time. |
| Find | TEXTOTARGET returned 100 hits. Next advanced from 1 to 2. |
| Memory | About 215–220 MiB PSS with the large log in the scroll runs. About 294 MiB with the four log sizes open together. |

Each accepted pass used four scripted upward swipes in View mode, with the keyboard hidden. Perfetto FrameTimeline actual surface frames for the device-test activity were counted by presentation type and jank flags. All accepted frames reported on-time presentation and no jank. This does not measure touch latency or imply a constant frame rate during idle periods. An initial 120 Hz batch with the keyboard open was discarded. The previous minimum and peak settings were restored and checked.

The 1 MB Downloads fixture reproduced a false external-change warning on the second save, although the underlying bytes matched the previous explicit write. The implementation had limited delayed metadata verification to 64 KiB. The updated build also checks larger files when metadata looks stale. The file worker retries for up to 280 ms of added delay, then checks bytes using two buffers of up to 64 KiB each. Unconfirmed external changes still require caution. The build, lint, JVM and notices tasks passed, as did 44 targeted Android 17 emulator tests covering provider I/O and file operations, including a competing change in the last partial block.

An unsaved test marker and caret survived the in-place update without changing source bytes. The old version's stale metadata required one confirmation after independently verifying the file. On the updated build (`940d987a`), three insert/save/delete/save cycles completed without another warning. All six SHA-256 comparisons matched and the last save restored the original fixture.

Five 100 MB reopens on the updated build measured 799, 939, 915, 1,001 and 917 ms from dispatching the picker tap to the first host sample matching the visible title. Median was 917 ms. Each reopen was preceded by closing the tab and followed by verifying a nonempty 2,048-character editor accessibility window. These are coarse observations that include the picker, ADB and screen polling overhead. They are not exact first-text draw measurements.

Cloud writes and grant revocation, hardware keyboard and spoken TalkBack, reboot and memory-pressure recovery, long thermal runs and removable storage remain outside this pass.
