# File I/O and startup verification

Measured on 17 December 2026 using a disposable Pixel 9a Google APIs emulator, API 37, ARM64, 16 KB pages. Baseline code was `2357882` with the benchmark harness added. The same emulator and Android debug harness ran all three configurations. The optimized configuration used the Rust library from the release build. Its packaged ARM64 library matched the one in the release APK by SHA-1. These are emulator results with local cache files, not physical device or remote provider timings.

## Timing results

Each cell gives the median in milliseconds followed by the minimum and maximum across five runs after one warm-up per size. The fixture uses decimal MB, 999 ASCII characters and a newline per line, plain text and no wrapping. The test creates the fixture just before opening it. Filesystem caches can therefore be warm.

Open call and save call measure how long the corresponding method occupies the UI thread. Zero indicates less than one clock tick at millisecond resolution. Draw measures from requesting the open to the first matching draw callback. It does not measure display presentation. Save measures until the UI can observe the clean revision, using polling with a 5 ms delay. Each run inserts a single character, saves, then compares the complete file against the expected bytes.

| Build | MB | Open call | Draw | Save call | Save complete |
| --- | ---: | ---: | ---: | ---: | ---: |
| Phase 3 debug | 1 | 17 (15–19) | 32 (16–45) | 17 (16–20) | 27 (18–35) |
| Phase 3 debug | 10 | 131 (131–142) | 133 (132–151) | 144 (143–158) | 151 (150–163) |
| Phase 3 debug | 50 | 625 (621–678) | 633 (627–691) | 706 (690–771) | 716 (700–786) |
| Phase 3 debug | 100 | 1291 (1263–1318) | 1314 (1275–1338) | 1397 (1366–1433) | 1418 (1367–1453) |
| Phase 4 debug | 1 | 0 (0–0) | 16 (16–16) | 0 (0–0) | 19 (13–23) |
| Phase 4 debug | 10 | 0 (0–1) | 116 (99–118) | 0 (0–1) | 17 (16–18) |
| Phase 4 debug | 50 | 0 (0–1) | 508 (483–516) | 0 (0–0) | 33 (32–69) |
| Phase 4 debug | 100 | 0 (0–0) | 960 (957–1006) | 0 (0–1) | 83 (64–84) |
| Phase 4 optimized Rust | 1 | 0 (0–1) | 14 (9–18) | 0 (0–0) | 16 (15–19) |
| Phase 4 optimized Rust | 10 | 0 (0–0) | 17 (15–18) | 0 (0–0) | 17 (16–18) |
| Phase 4 optimized Rust | 50 | 0 (0–1) | 32 (31–34) | 0 (0–1) | 33 (31–33) |
| Phase 4 optimized Rust | 100 | 0 (0–0) | 45 (43–52) | 0 (0–1) | 53 (50–71) |

The comparable before/after pair is the two debug rows at each size. At 100 MB, four of five debug draws and all five optimized draws took less than one second. The slowest debug draw took 1,006 ms. Neither a draw callback nor a short enqueue time guarantees smooth scrolling. The asynchronous change removes disk I/O and decoding from the UI thread. Syntax state recovery, line wrapping and rendering remain separate costs.

## Startup

A separate ActivityScenario test restored a small active note and a 100 MB inactive draft. In a single debug run the test could observe the active tab at 944 ms and both tabs at 1,774 ms. With optimized Rust the corresponding measurements were 947 ms and 947 ms. Those observations include activity launch, test synchronization and polling. They are not a cold-start benchmark. The test verifies the active ID, order and large document length.

## Reproduction

Use only a disposable emulator. The instrumentation suite clears the app's private test drafts. Install the matching ARM64 debug APK and Android test APK. The normal suite runs a 1 MB smoke test. For the larger matrix run the following command, then filter logcat to the current run's process and `TextoBench` tag.

```sh
adb -s emulator-5562 shell am instrument -w -e largeFiles true -e class xyz.kalalokia.texto.FilePerformanceTest xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
```

For a standard debug run build `assembleDebug assembleDebugAndroidTest`. For the optimized comparison include `assembleRelease` in the same Gradle invocation. The current cargoNdkBuild task selects the release native profile for the entire invocation when a requested task contains Release. Rebuild debug alone afterwards to restore the normal development profile.

Check the packaged library after switching profiles. In this run an incremental debug build kept the optimized binary. Copying the current debug libraries from `core-rs/target/{aarch64,x86_64}-linux-android/debug/` to the corresponding generated JNI directories and rebuilding restored the debug APK. A second debug matrix passed with a 100 MB median draw of 968 ms (942–982) and save of 83 ms (66–86).
