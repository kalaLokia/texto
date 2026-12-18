# Texto redesign · Phase 0

Measured 18 December 2026 on production source `6056454f275df039c86a605af1009f9634436156` with test-only additions on `codex/redesign-phase-0`. Use this run for comparisons with the [implementation plan](ui-redesign-implementation-plan.md). The [verification guide](verification.md) also contains earlier measurements.

## Environment and controls

- Pixel 9a AVD, serial `emulator-5576`, booted read-only without snapshots, headless, unlocked, no Texto package initially. Android 17 API 37, build CE2A.260420.051.A2/16418371, arm64-v8a, 16 KiB pages, 1080 × 2424 at 420 dpi. Display service reported 60.000004 Hz. Gboard 18.6.3.1002251336. Hardware keyboard IME display initially off.
- Host macOS arm64, JDK 25.0.4, Gradle 9.3.1, Rust 1.100.0, cargo-ndk 4.1.2, NDK 28.2.13676358, SDK platform 35. Both Android Rust targets installed.
- Routine suite used normal debug. Timings used the universal debug APK built with `-PoptimizedRust=true`. Local cache files were freshly written, with no page-cache flush. Process restarts leave OS caches warm. Decimal MB for files, binary MiB for memory.
- Unless indicated, entries are median (minimum–maximum) in ms, dropping run 0 and measuring runs 1–5. No exclusion of slow samples. A zero at millisecond resolution is below the timer's useful precision.

## Regression record

| Check | Result |
| --- | --- |
| Locked Cargo tests and all-target Clippy with warnings denied | 56 passed, Clippy clean |
| JVM debug tests | 20 passed, explicitly rerun |
| Debug lint | 0 errors, 382 warnings |
| Original Android suite | 130 passed in 125.044 s |
| Optimized file, search and safety matrix | 7 passed |
| Additional fixtures, provider and interaction suite | 6 passed |

The original suite covers five-tab reorder and restart, shared Unicode in View, read-only input, save races, provider failures, composing text, search invalidation, one-step replacement undo, offline Mermaid success and error, and the Reader size boundary. See `ReleaseReadinessTest`, `FileOperationsTest`, `EditorPadDeepQAInstrumentedTest` and `SearchSafetyTest`.

`RedesignFixtureTest` compares saved bytes with UTF-8 input for a short multilingual note with combining marks and emoji, 1,000 CSV rows wrapped at 40 columns, one million ASCII characters on one line, mixed CRLF/LF/CR and Markdown. The checkout has no gallery source. The synthetic Orchid.md follows the [specified counts](ui-redesign.md) with a final newline, 28 logical lines, eight occurrences of “trail” and two on lines 4–6. It checks Find offsets and HTML generation. These are document-level checks. The slow provider case uses a synthetic read-only pipe.

All 12 large syntax invocations, the six fresh-process draw probes, the traced repeat and the final nine focused tests passed. The final provider test holds the open operation on the file worker until an edit completes on the main thread. No fatal exception, ANR or JNI fatal diagnostic appeared in the inspected logcat captures. Existing lint debt includes four UnsafeIntentLaunch reports. No functional test failure was observed.

**Editor walkthrough.** Enabled the soft keyboard in the disposable session. Tapped Gboard suggestions, used the Tab accessory key and dismissed the keyboard. The accessory row and status stayed above Gboard and the canvas expanded on dismissal. After draft publication and force-stop, the dirty note reopened at line 1, column 10. In a second edit, tapping “yo-yo” replaced “oyyo” and Ctrl+Z restored “oyyo”, confirmed in published text. A second cold restart with a synthetic 100 MB inactive draft restored both tabs, the dirty note active and the caret at column 13. Automated tests cover five-tab reorder and byte preservation separately.

**Pending coverage.** Physical 60/120 Hz sign-off, other API levels, x86_64 execution, a real remote provider, the original gallery source, full viewport color completion and touch-to-display latency remain unverified. No production behavior changed.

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

[Per-run measurements](ui-redesign-scroll.csv) include warm-up 0. Each pass scrolls three lines per Choreographer callback for 360 intervals. The p95 columns summarize five per-pass percentiles. Window FrameMetrics measures drawing independently. Counts represent long intervals, which can span multiple missed refreshes.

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

## Phase 2 save routing follow-up

On 2026-12-18, the disposable Pixel 9a ran the optimized ARM64 FilePerformanceTest with largeFiles enabled. The first three Phase 2 passes were followed by two control passes from Phase 1 commit `1fb0aa5` and one more Phase 2 pass on the same emulator. Both builds used identical native libraries. Each pass excluded run 0 and verified all saved bytes.

| 100 MB measurement | Phase 0 | Phase 1 control (10 samples) | Phase 2 (20 samples) |
| --- | ---: | ---: | ---: |
| Median first draw, ms | 41 | 46.5 | 50 |
| Median save to clean, ms | 66 | 65.5 | 66 |

Phase 2 first draw exceeded the original regression threshold. The Phase 1 control also exceeded it. The difference between these builds was 7.5%, below the 10% relative threshold. The cause of the drift from Phase 0 remains open. Repeat the control before advancing phases. Phase 2 save calls returned in 0–1 ms, with one save-to-clean sample of 99 ms. In four recovery checks the active note drew in 299–380 ms and both tabs in 387–529 ms. The active note drew first every time.

### Source version checks

With conflict detection enabled, three optimized Pixel 9a passes on 2026-12-18 produced 15 measured 100 MB samples after excluding run 0 from each pass. Median first draw was 48 ms (40–60) and median save to clean was 67 ms (49–73). The UI save call returned in 0–1 ms. Active recovery drew in 297, 311 and 369 ms, ahead of both tabs at 467, 498 and 471 ms. Save stayed within budget. The earlier first-draw difference from Phase 0 remains open.

### Staged reload follow-up

On 2026-12-18, three optimized Pixel 9a passes yielded 15 measured 100 MB samples excluding run 0. Median first draw was 47 ms (38–57) and save to clean was 54 ms (45–70). The active note drew in 502, 370 and 331 ms, with both tabs drawn in 622, 479 and 458 ms. The first recovery slowdown did not repeat. These measure the existing open, save and recovery paths. Reload itself was tested for correctness. First draw remains above the Phase 0 baseline.

### Recovery and save feedback

On 2026-12-18 the disposable Pixel 9a ran three optimized FilePerformanceTest passes and three additional active-first recovery checks. The packaged ARM64 library matched the stripped release library. Excluding run 0 from each file pass, 15 local 100 MB samples gave a median first draw of 45 ms (40–59) and save to clean of 67 ms (53–86). The UI save call returned in 0–1 ms. Both medians were within the regression budget against Phase 0 and the Phase 1 control. The earlier first-draw slowdown did not recur in this sample.

Excluding one recovery warm-up, the active note drew in a median 319 ms (277–396) and both tabs in 395 ms (374–486). The active note drew first in all six runs. The recovery fixture uses a clean active note and a 100 MB inactive draft. A separate manual check with private storage made unwritable verified the warning with Gboard open and dismissed, Details, Retry after restoring access, and the unsaved notice after a cold restart.
