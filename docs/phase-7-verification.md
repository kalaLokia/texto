# Pre-redesign regression review

17 December 2026 · Local main `31b0c88` · Phase 6 `b166c7e` and the Phase 7 changes in this review

## Scope and result

The review covered the stabilization work before the visual redesign. The original baseline had 45 Rust, 18 JVM and 93 Android tests. The signed Phase 6 commit passed all 124 of its Android tests again. The review added six Android tests in `ReleaseReadinessTest`.

| Check | Result |
| --- | --- |
| Locked Rust tests and strict Clippy | 56 passed, no Clippy errors |
| JVM tests | 20 passed |
| Android instrumentation | 130 passed |
| Large-file matrix | 8 benchmark and safety tests passed with optimized Rust |
| Packaging | Debug, minified release and universal APKs checked for ARM64 and x86_64 |
| Android lint | 0 errors and 375 warnings |

The emulator was a disposable read-only Pixel 9a Google APIs image, API 37, ARM64, 16 KiB pages, 60 Hz, 1080 × 2424. It booted without snapshots and initially reported thermal status 0. Instrumentation ran with Gboard and the virtual keyboard enabled. A temporary ARM64 release APK was signed with the development key for the R8 walkthrough. No distribution credentials were used.

## Issues found and corrected

1. After a debug build, a successful release build could package the debug Rust binary. Both ARM64 APKs had the same debug library hash. Gradle now runs separate native tasks and copies from the selected Cargo profile into separate generated directories. Both task orders, normal debug, explicitly optimized debug, and the return to normal debug were checked. The per-ABI and universal APKs contain matching libraries. All 53 JNI exports were present for each ABI. All native load segments and APK alignment checks passed for 16 KiB pages.
2. A status refresh reset the line and column after an edit. The position now comes from the active selection and CR documents show CR. Tests cover edits, selections and switching away and back.
3. A shorter replacement could leave following text selected. Single Replace now moves the caret after the insertion. Replace All collapses the old selection at its start. Tests verify the unaffected suffix and one-step undo.
4. An invalid Mermaid block left a second error SVG after the article. An initial test checked only for the intended fallback. A stricter test reproduced the duplicate and passed after rendering into the source block itself. It verifies one valid SVG, one readable error, the failed source, and the last paragraph with network loading blocked.

## Walkthrough and regression coverage

- **Keyboard and restore.** Compared the earlier launch and Gboard screenshots with the minified build. The tab strip, editor, status bar and extra keys retained their layout. A real Gboard tap changed `devloper` to `developer`. After the draft had time to publish, a force-stop and cold launch restored the correction and cursor in a new process. The status bar showed column 11 including Gboard's trailing space.
- **Editing.** Tested composition, UTF-16 ranges, deletion, gestures, selection, gutter actions, keyboard visibility, extra keys, undo/redo, wrap geometry, modes, settings and themes. The minified app also ran Find, Replace All and undo.
- **Files and tabs.** Covered new tabs, external open, shared Unicode text, CLI file and directory intents, switching, reordering, closing and recovery of five tabs. Tested read-only guards, provider streams, revoked access, failed writes, save races, exact bytes, format preservation and draft publication. A shell-owned test path was denied on the emulator. An external file opened in View mode from Downloads after enabling all-files access on the disposable emulator.
- **Reader.** Checked offline Markdown and Mermaid, error handling, the 5 MiB limit, reader theme isolation, stale results after switching or closing tabs and restoration of editor state. Reopening the external Markdown fixture in the final minified build showed one diagram, one inline error with its source and no duplicate graphic after the last paragraph.
- **Search and syntax.** Tested stale work, cancellation, invalid regexes, capture expansion beyond the highlight limit, navigation, go-to-line, lexer convergence, Unicode boundaries and wrap updates.

At the end of the walkthrough, the emulator's retained crash and event logs contained no Texto crashes or ANRs.

## Large-file repeat

The Android debug harness used the same optimized native libraries as the release APKs. Fixtures used local cache files. One warm-up preceded five measured runs. Times are medians in milliseconds with the range in parentheses. The matrix ran before the last Markdown-only fix.

| 100 MB workload | Earlier optimized measurement | Review |
| --- | ---: | ---: |
| Open to first draw | 45 | 46 (44–49) |
| Save to clean revision | 53 | 50 (49–82) |
| Absent search | 18 | 18 (18–18) |
| Search at EOF | 18 | 18 (18–19) |
| Replace All | 19 | 19 (18–19) |
| Find bar to EOF result including debounce | 148 | 145 (143–149) |
| Line 500,000 jump, no wrap | 19.77 | 21.26 (20.74–21.92) |
| Line 500,000 jump, wrap | 17.30 | 16.84 (15.95–19.32) |
| Wrapped edit at start | 16.94 | 16.94 (15.73–24.10) |

Scrolling covered 360 intervals per mode. The p95 interval was 16.67 ms in each. Three unwrapped and five wrapped intervals exceeded 20 ms. First draw does not imply that colors have finished rendering. See the [file](phase-4-verification.md), [search](phase-5-verification.md) and [frame](phase-6-verification.md) reports for methodology and earlier variation.

## Boundaries and remaining risks

- Only API 37 images were installed. Minimum API 26, target API 35, x86_64 execution, physical hardware and 120 Hz remain unverified. The test results do not establish device-wide frame guarantees.
- Lint still flags incoming shared URI handling under `UnsafeIntentLaunch`. The share path restricts schemes and checks grants. A security audit of arbitrary senders and third-party storage providers was outside this regression pass.
- A process killed before draft publication can lose recent edits. External providers can still leave partial files after transfer failures. Long regex calls and single very long lexer lines can delay cancellation.
- No redesign, distribution signing, push or merge is part of this review.
