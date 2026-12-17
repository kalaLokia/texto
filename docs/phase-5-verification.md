# Phase 5 search verification

Measured on 17 December 2026 on a disposable Pixel 9a Google APIs emulator, API 37, ARM64, 16 KiB pages. Phase 4 was rebuilt from the signed commit `259981f`. Both phases use the same Android debug benchmark harness. The optimized configuration uses the Rust library verified against the release APK.

## Core timings

Cells show median milliseconds and range over five runs after a warm-up at each size. Each decimal MB contains 1,000 ASCII lines of 1,000 bytes each, including LF. The test adds a single marker at EOF. Queries cover absent text, the marker, the first 1,000 frequent matches, and a literal crossing LF once per MB. Replace All shortens one token per MB and undo restores the original length and sampled content. Timings include the document wrapper and JNI, excluding file opening, typing delay and UI work. A zero is below the clock's millisecond resolution.

| Build | MB | Absent | EOF | Frequent | Multiline | Replace All | Undo |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Phase 4 debug | 1 | 6 (6–14) | 7 (6–15) | 4 (4–9) | 6 (6–7) | 6 (6–7) | 0 (0–0) |
| Phase 4 debug | 10 | 313 (312–317) | 314 (311–320) | 5 (5–5) | 60 (59–62) | 313 (311–318) | 0 (0–1) |
| Phase 4 debug | 50 | 1570 (1566–1580) | 1571 (1569–1579) | 5 (5–5) | 330 (330–333) | 1573 (1566–1579) | 0 (0–1) |
| Phase 4 debug | 100 | 3186 (3178–3371) | 3233 (3196–3350) | 5 (5–6) | 748 (744–785) | 3217 (3183–3357) | 1 (0–1) |
| Phase 5 debug | 1 | 7 (6–7) | 7 (6–10) | 1 (0–2) | 7 (6–7) | 7 (6–12) | 0 (0–0) |
| Phase 5 debug | 10 | 60 (58–61) | 59 (59–60) | 1 (1–1) | 59 (59–60) | 64 (64–65) | 0 (0–0) |
| Phase 5 debug | 50 | 295 (293–299) | 296 (293–298) | 1 (1–2) | 295 (294–298) | 317 (316–321) | 0 (0–0) |
| Phase 5 debug | 100 | 591 (589–596) | 592 (591–595) | 1 (1–1) | 593 (590–594) | 638 (635–639) | 0 (0–0) |
| Phase 5 optimized Rust | 1 | 1 (0–1) | 0 (0–1) | 0 (0–1) | 0 (0–1) | 0 (0–1) | 0 (0–0) |
| Phase 5 optimized Rust | 10 | 2 (1–5) | 2 (1–8) | 0 (0–1) | 2 (1–7) | 2 (1–20) | 0 (0–0) |
| Phase 5 optimized Rust | 50 | 9 (8–9) | 8 (8–9) | 0 (0–1) | 8 (8–9) | 9 (9–9) | 0 (0–0) |
| Phase 5 optimized Rust | 100 | 18 (17–18) | 18 (17–19) | 0 (0–1) | 17 (17–18) | 19 (19–19) | 0 (0–0) |

## Memory and 100 MB interaction

- Phase 4 debug reached a process high-water mark of 402.7 MiB during the matrix.
- Phase 5 debug reached a process high-water mark of 376.3 MiB during the matrix.
  The Find bar took 749 (732–758) ms to report the EOF match including debounce and polling. First observation took 2,971 ms. Setting the final query took 0 (0–1) ms. Cancellation to worker exit took 410 (83–511) µs for absent text and 51 (45–98) µs for dense replacement.
- Phase 5 optimized Rust reached a process high-water mark of 374.9 MiB during the matrix.
  The Find bar took 148 (144–162) ms to report the EOF match including debounce and polling. First observation took 209 ms. Setting the final query took 0 (0–1) ms. Cancellation to worker exit took 88 (76–103) µs for absent text and 55 (48–82) µs for dense replacement.

Memory comes from the process VmHWM counter and includes the runtime, file load, previous runs and allocator reuse. The Find bar test changes a query twice in one UI callback and waits for the latest result. First observation includes cold navigation and UI work. The test does not isolate rendering cost or establish frame rates. Cancellation is requested 10 ms after worker startup, timed through thread join. These measurements apply to the tested literal patterns. A long regex call can delay native cancellation. The request identity check still prevents stale results from reaching the UI.

## Data safety

The emulator tests compare the complete source file after a concurrent edit interrupts dense replacement, verify the new edit and current match position, reject stale publication, and check tab changes and closing Find. A separate test replaces 1,300 captured pairs after emoji, checks the 1,000 highlight limit, undoes and redoes the operation and restores the replacement from the draft. Rust tests cover zero-width matches, multiline windows, Unicode offsets, anchors and undo history.

## Reproduction

Use a disposable emulator because the tests clear private test drafts. Install matching debug and instrumentation APKs. Run the following command and filter logcat by the current process and `SearchBench`. Omit the safety class for the Phase 4 comparison. Use the [native profile checks](phase-4-verification.md#reproduction) when changing build profiles.

```sh
adb -s emulator-5562 shell am instrument -w -e largeFiles true -e class xyz.kalalokia.texto.SearchPerformanceTest,xyz.kalalokia.texto.SearchSafetyTest xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
```
