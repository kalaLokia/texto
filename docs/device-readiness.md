# Physical test candidate · 28 December 2026

The candidate is based on local main `d45f8e3` plus the changes on `codex/device-readiness`. Use the hash below to identify the exact build. The [phone checklist](physical-device-testing.md) covers setup and measurements. The first physical pass is recorded below. Production signing remains separate.

## Changes and checks

- The editor draws selection rectangles without allocating a rectangle per row. Typing dismisses the stale floating cursor menu. Regression tests exercise both insertion and replacement of a reversed selection.
- Settings dismisses transient choices and the line ending popup on teardown. MainActivity tracks close, storage and tab prompts. Tests recreate with windows open, check dismissal and verify the dirty draft survives. Format and syntax rows expose selection to accessibility services. The search resize action uses string resources.
- Reviewed asynchronous publication and cleanup across the file queue, search, text tools, viewport workers, draft store and Reader. A 20-cycle Android 8 Reader run retained one WebView during cache use, zero after idle and zero pages after destruction. This is scoped evidence, not a general heap leak guarantee.
- Android lint reported 0 errors and 250 debug, 250 release and 252 device warnings. The remaining warnings include string localization, Kotlin helpers, obsolete resources and touch accessibility. The two intent reports trace URI extraction to a write-permission check. That path checks the URI scheme and does not launch a nested intent. Reader scripts still require review when the offline bundle changes. File, content and network loading remain disabled in the WebView.
- The signed device build uses a separate application ID, launcher label and AndroidX startup authority. Its terminal help points at the correct installed component. Instrumentation targets the ordinary optimized debug build on disposable emulators only.
- Android 8, 15 and 17 were exercised on ARM64 emulators. An earlier Android 15 run lost input focus in the display compositor. A fresh emulator with host graphics passed the edge navigation suite. A second density exposed a fixture that wrapped too little to trigger automatic CSV bands. The test now sizes the data from measured character width and explicitly checks that it spans at least four rows. A dedicated 280 dpi rerun passed.

## Reproducing the candidate

Use the toolchain from the [README](../README.md), then run the following commands. Follow the [emulator-only instructions](verification.md) for instrumentation. Keep the ARM64 device APK for the actual phone.

```sh
cargo test --locked --manifest-path core-rs/Cargo.toml
cargo clippy --locked --manifest-path core-rs/Cargo.toml --all-targets -- -D warnings
./gradlew --offline -PoptimizedRust=true testDebugUnitTest assembleDebug assembleDebugAndroidTest \
  assembleRelease assembleDevice lintDebug lintRelease lintDevice verifyNotices
```

The first full runs on unchanged main completed on Android 8 and were interrupted on the newer APIs. The complete three-platform comparison uses the candidate. Instrumentation runs on optimized debug so package identity, test-only access and private field names are preserved. The release-like device APK is exercised separately. One opt-in Reader benchmark per default run is counted by the runner but skipped by assumption. Run its workloads separately as described below and in the verification guide.

## Emulator results before the physical save fix

| ARM64 emulator | Passed | Opt-in benchmark skipped | Failed | Signed APK launch |
| --- | ---: | ---: | ---: | --- |
| Android 8, API 26 | 331 | 1 | 0 | Passed |
| Android 15, API 35 | 379 | 1 | 0 | Passed |
| Android 17, API 37 | 379 | 1 | 0 | Passed |

All 90 Rust tests, Clippy with warnings denied, 42 JVM tests, notice verification, builds and lint tasks passed. Under concurrent build and emulator load the host Rust file test first took 4.03 s against its 1.5 s limit. The unchanged test measured 1.09 s after emulator shutdown. The isolated app launched alongside the regular installation on all three APIs. On API 37 typing dismissed the cursor menu and the same draft remained visible with Gboard shown and hidden. Log scans found no app crash, ANR or JNI fatal error.

The fixture checksums, exact 100 MB length, 500,000 lines, 100 matches and valid million-element JSON were verified. Capture smoke tests recorded Android 8 gfxinfo and Android 17 startup, memory, frame statistics and a 7 s Perfetto trace. These recordings verify collection only.

## Size and packaging

The Android Gradle plugin stays at 8.13.2. Its optimized resource shrinker is experimental and enabled for minified builds. No runtime dependency was added. Compare unsigned APKs with [the recorded Phase 0 sizes](post-phase-10-verification.md). Do not use the test signature as a production signature.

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

An unsaved test marker and caret survived the in-place update without changing source bytes. The old version's stale metadata required one confirmation after independently verifying the file. On the updated build (`940d987a`), three insert/save/delete/save cycles completed without another warning. All six SHA-256 comparisons matched and the last save restored the original fixture. Full emulator suite counts above precede this storage change.

Five 100 MB reopens on the updated build measured 799, 939, 915, 1,001 and 917 ms from dispatching the picker tap to the first host sample matching the visible title. Median was 917 ms. Each reopen was preceded by closing the tab and followed by verifying a nonempty 2,048-character editor accessibility window. These are coarse observations that include the picker, ADB and screen polling overhead. They are not exact first-text draw measurements.

Cloud writes and grant revocation, hardware keyboard and spoken TalkBack, reboot and memory-pressure recovery, long thermal runs and removable storage remain outside this pass.

## Final review

The Android 17 rerun after the Downloads fix recorded 379 passes, one skipped opt-in Reader benchmark and one failure in 381 tests. The rotation test measured the viewport while Android was restoring the keyboard. It now hides the keyboard and waits for layout before measuring the tool sheet. All 16 extra-key tests passed on a fresh emulator and the affected test passed two additional runs. Only the affected suite was repeated after this test change.

## Benchmarks and limits

The Android 15 optimized debug file matrix opened, edited, saved and compared every byte at 1, 10, 50 and 100 decimal MB. After one warm-up the 100 MB first matching draw was 49 ms median (44–54), save-to-clean 100 ms (85–101). These local synthetic measurements precede the final cursor-menu fix. They exclude display presentation and cloud provider latency.

The legacy Reader benchmark cancels an immediate open, reopens 5 MiB of long words, waits for content height and Find and compares all source characters after closing. Android 8 took 12,737 ms on the first candidate and 13,759 ms on the final rerun, above the 8 s target. Both preserved the source. CSS and additional word-break experiments did not establish an acceptable equivalent layout within budget. Keep this workload on the release checklist. The existing delayed progress feedback and immediate Back path remain available. Repeat on a disposable emulator with the optimized debug app and matching test APK installed.

```sh
adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e readerPerf longWords \
  -e class xyz.kalalokia.texto.ReaderPerformanceTest \
  xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
```

Android 15 and 17 logged intermittent WindowLeaked diagnostics in the system LocalFloatingToolbarPopup and RemoteFloatingToolbarPopup during rapid activity teardown. The app finishes the selection action mode on exit. Verify fast selection, typing and leaving the editor on a real phone. This remains open. No physical frame-rate, cloud durability, spoken accessibility or thermal results are implied by the emulator runs.
