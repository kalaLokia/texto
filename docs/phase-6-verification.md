# Phase 6 syntax and frame verification

17 December 2026 · Disposable Pixel 9a Google APIs emulator · API 37 · ARM64 · 16 KiB pages · 60 Hz

Both builds used the Android debug harness with the optimized native library. The packaged ARM64 libraries matched their respective release APKs. The Phase 5 baseline was rebuilt from signed commit `cf7cf93`. The local 100 MB Rust fixture contains 500,000 LF-terminated lines of 200 ASCII bytes each, including declarations and line comments. The navigation benchmark validates the destination, edit length, dirty state and unchanged source size.

## Navigation and editing

Phase 6 A and B are repeat steady comparisons with the same final APK. A host debug build ran during the first comparison. The second ran without a build. Median milliseconds with range over five runs after a warm-up in each mode. Every run switches from plain text to Rust to clear the lexer state, jumps to line 500,000, returns to the start, inserts a space and revisits line 500,000. Each timer ends at a UI callback posted during the next draw. This includes frame scheduling. The first draw may show plain text while colors arrive. These measurements do not establish display presentation or time to final colors.

| Build | Wrap | Cold jump | Return to start | Edit at start | Revisit |
| --- | --- | ---: | ---: | ---: | ---: |
| Phase 5 | Off | 509.92 (504.67–514.39) | 12.42 (6.15–24.01) | 19.75 (13.39–22.21) | 508.94 (503.85–509.24) |
| Phase 5 | On | 509.74 (501.53–515.50) | 13.83 (9.47–20.66) | 150.27 (145.27–168.15) | 509.51 (506.73–516.56) |
| Phase 6 A | Off | 20.33 (19.15–22.03) | 18.91 (14.40–21.69) | 15.99 (10.22–16.41) | 16.32 (14.49–17.18) |
| Phase 6 A | On | 17.18 (16.32–26.53) | 16.80 (16.29–16.96) | 17.26 (16.80–19.07) | 17.00 (16.53–19.02) |
| Phase 6 B | Off | 19.77 (17.33–22.49) | 19.08 (18.02–22.24) | 16.34 (13.70–20.72) | 16.49 (14.52–18.80) |
| Phase 6 B | On | 17.30 (16.12–18.57) | 16.74 (16.44–17.09) | 16.94 (16.89–19.22) | 17.03 (16.02–21.04) |

The separate lexer probe times the document wrapper and JNI call for the last source line with a cold prefix, followed immediately by the same request. It includes state propagation, token packing and conversion. The direct warm probe bypasses the Android page cache.

- Phase 5 took 485.38 (483.63–491.18) ms cold and 10 µs warm. Enabling wrap took 143.3 ms in one observation. Process peak RSS reached 716.1 MiB.
- Phase 6 A took 46.96 (45.69–55.47) ms cold and 15 µs warm. Enabling wrap took 25.0 ms in one observation. Process peak RSS reached 615.2 MiB.
- Phase 6 B took 61.61 (57.38–80.31) ms cold and 15 µs warm. Enabling wrap took 26.2 ms in one observation. Process peak RSS reached 615.6 MiB.

The checkpoint lookup can scan up to 127 preceding lines for a warm native call. Canvas reuses the cached page across frames. Peak RSS includes the runtime, fixture loading, draft writes and graphics allocations. A single high-water mark does not measure the memory of the lexer alone.

## Scrolling

The test scrolls three visual rows per Choreographer callback. Draw time comes from Android Window FrameMetrics. Frame intervals are differences between Choreographer timestamps. All times are milliseconds. Steady runs allow 750 ms and wait for the draft writer before scrolling. The mixed run starts scrolling immediately after the last navigation so background work can overlap.

| Build | Wrap | Median draw | p95 draw | p95 frame interval | Intervals over 20 ms |
| --- | --- | ---: | ---: | ---: | ---: |
| Phase 5 | Off | 1.324 | 2.282 | 16.67 | 6/360 |
| Phase 5 | On | 0.414 | 0.554 | 16.67 | 3/360 |
| Phase 6 A | Off | 1.381 | 3.405 | 16.67 | 4/360 |
| Phase 6 A | On | 0.282 | 0.442 | 16.67 | 5/360 |
| Phase 6 B | Off | 1.349 | 2.257 | 16.67 | 4/360 |
| Phase 6 B | On | 0.308 | 0.448 | 16.67 | 4/360 |
| Phase 6 mixed | Off | 1.403 | 1.670 | 16.67 | 4/360 |
| Phase 6 mixed | On | 0.278 | 0.433 | 16.67 | 4/360 |

An earlier 180-frame mixed test before the ASCII wrap optimization had 14 wrapped intervals above 20 ms and a 33.33 ms p95 on Phase 6. The longer mixed rerun and the steady comparisons above did not reproduce that p95. Draft timing, scheduling and emulator load can overlap. The results do not isolate a cause. Returning to the first line took 3–7 ms longer at the median in both final comparisons. That measurement starts immediately after the preceding jump, so the two versions enter it at different points in the frame cycle. The harness cannot attribute this difference to a specific operation. An unwrapped draw p95 of 3.405 ms in run A fell to 2.257 ms in run B. Physical hardware and 120 Hz remain untested.

## Separate debug trace

An Android `atrace` capture of the `gfx` and `view` categories covered the large-file test with unoptimized Rust. The main thread recorded 899 complete Choreographer frame callbacks. Their p95 duration was 6.67 ms and the longest was 118.07 ms during the second callback at activity startup. These are callback durations, distinct from intervals between frame timestamps. The two scroll samples had two and three intervals above 20 ms respectively.

Before the ASCII layout fast path, enabling wrap took 2,060 ms on this debug workload. The final debug observation was 58 ms. The direct cold lexer call still took about 1.57 seconds in debug, while unwrapped navigation reached its first draw in a median 20.77 ms. The native scan runs on the highlighting worker in the editor. Complex lines and Unicode-heavy input can have different costs, and a single long line can delay cancellation.

## Correctness and reproduction

Host tests compare checkpoints against sequential tokenization across multiline syntax, edits, undo, redo and language switches. They check cancellation, convergence, Unicode delimiters and long lines. Emulator tests cover rapid scrolling, stale page rejection, document closure and incremental row counts against full layouts including CRLF edits.

Use a disposable emulator because instrumentation clears private test drafts. Build with `./gradlew -PoptimizedRust=true assembleDebug assembleDebugAndroidTest assembleRelease` and check the native profile as described in the [Phase 4 notes](phase-4-verification.md#reproduction). Install matching debug and instrumentation APKs and filter logcat by test process and `SyntaxBench`. Add `-e mixed true` to omit the settling interval.

```sh
adb -s emulator-5562 shell am instrument -w -e largeFiles true -e class xyz.kalalokia.texto.SyntaxPerformanceTest xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
```
