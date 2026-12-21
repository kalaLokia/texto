# Phase 9 offline Markdown Reader

Measured 21 December 2026 on a disposable Pixel 9a emulator. The
[Phase 0 record](ui-redesign-baseline.md) covered Reader behavior but had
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
samples](reader-openings.csv) for individual values.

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
wrapper. The final [cleanup run](reader-memory.csv) recorded one WebView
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

Milliseconds, median (minimum–maximum) over five measured process starts per fixture and build. Each process opens the same page twice. Run 0 is kept in the [raw timings](reader-openings.csv) and excluded from these tables. A and B are separate passes in opposite order.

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

Each build starts a fresh process, opens the diagram page cold and cached, then performs 20 open → change theme → close cycles. Each theme change waits for a new page and SVG before closing. Theme times below cover the page callback. Memory figures are MiB from the app process. [Raw memory samples](reader-memory.csv) include Java and native allocations, live weak references and RSS high-water marks.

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
