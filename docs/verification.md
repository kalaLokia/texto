# Verifying Texto

Run commands from the repository root after installing the [build prerequisites](building.md#prerequisites). Use synthetic files. **Instrumentation clears Texto’s private drafts.** Use a disposable emulator and check its serial before installing or running tests.

## Aspen stable upgrade

Use the published [0.1.0 beta](https://github.com/kalaLokia/texto/releases/tag/v0.1.0) as the upgrade baseline. Verify its checksum and certificate first. On a disposable emulator, open a synthetic CRLF file through the system picker, make an unsaved edit in another tab and change word wrap. Record the tab order, active tab, source hash and persisted permission. Background the app before installing the signed build 5 with `adb install -r`. Check the same state after reopening and after a cold start. Confirm the source bytes are unchanged and About shows 1.0.0 (5) without a Beta badge.

Also test a fresh install on a disposable emulator. Keep the signed install separate from instrumentation. Before production signing, rehearse the upgrade with both APKs signed by the same disposable key. Record this separately from production certificate verification.

## Phone testing

Follow the [isolated device checklist](#physical-device-checklist). Keep instrumentation on disposable emulators.

## Routine checks

```sh
load_test=io::tests::test_100mb_file_load_performance
cargo test --locked --manifest-path core-rs/Cargo.toml -- --skip "$load_test"
cargo test --locked --manifest-path core-rs/Cargo.toml --lib -- --exact "$load_test" --nocapture
cargo test --locked --manifest-path core-rs/Cargo.toml --release --lib -- --exact "$load_test" --nocapture
cargo clippy --locked --manifest-path core-rs/Cargo.toml --all-targets -- -D warnings
./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
adb devices -l
```

Run the three Cargo test commands in sequence. The last two each run the 100 MB
load alone and print the elapsed time. Local debug loads must finish in under
1.5 seconds. On GitHub Actions, a debug load above 2 seconds emits a warning
and the optimized check still runs. Optimized loads must finish in under
1 second everywhere. All correctness assertions remain mandatory. These checks
time the host Rust loader only. Measure Android time to first draw separately.

Set `ANDROID_SERIAL` to the disposable emulator shown by ADB. Confirm it has booted and is unlocked. Run the following block again after rebuilding either APK.

```sh
adb -s "${ANDROID_SERIAL:?Set the disposable emulator serial}" shell getprop sys.boot_completed
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/debug/app-universal-debug.apk
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
runner=xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$ANDROID_SERIAL" shell am instrument -w "$runner"
```

Check the runner’s final test count and failures. Inspect logcat for crashes, ANRs and JNI errors. For a focused run add `-e class xyz.kalalokia.texto.ReleaseReadinessTest` before the runner.

### Selection toolbar lifecycle

On a disposable emulator, start logcat before the run and keep it running through the last activity teardown. Run these cases with the optimized debug APK and test APK from the same build.

```sh
pkg=xyz.kalalokia.texto
cases="$pkg.EditorEditingInstrumentedTest,$pkg.EditorPolishAndFeaturesInstrumentedTest,$pkg.SelectionDragInstrumentedTest"
adb -s "${ANDROID_SERIAL:?Set the disposable emulator serial}" shell am instrument -w -e class "$cases" "$runner"
```

Check that a paused editor rejects late menu requests and preserves the selection direction. A Cut command from a dismissed menu must leave both the text and current toolbar untouched. If the selection or document revision changes while the menu remains open, a stale command must dismiss the menu without editing the text. Repeat with the keyboard open and closed. Select text, dismiss the menu and keep the editor open. Check that the popup disappears and that a new selection still works.

For rapid exits, inspect `WindowLeaked` stacks for `LocalFloatingToolbarPopup` or `RemoteFloatingToolbarPopup`. Android can log a window after the test that opened it finishes. Compare timestamps with the preceding activity teardown. Record framework diagnostics separately from failed assertions and check for any app-owned dialogs or popups in the stack.

## Regression checklist

| Area | What to verify |
| --- | --- |
| Input | Tap a real Gboard correction for a typo. Check the committed text, cursor, undo, emoji, selection, extra keys and keyboard insets. |
| Typing assistance | Enable each switch independently. Check partial indentation stops, empty list exit, padded numbering, checked task continuation, braces, apostrophes, emoji, paste, undo, Gboard suggestions and CRLF. Reset Editor and verify literal input. |
| Search options | Check each icon and long-press label in Find and Replace. Repeat with a fixed selection, with the keyboard open and closed and after rotation. |
| Nested editing | Start with a numbered parent, a hyphen child and a nested bullet. Enter continues the bullet, then restores the hyphen, the next number and a plain line. Repeat with Tab, Shift+Tab, Backspace and Shift+Enter. Check an intervening blank line, checkboxes, mixed tabs, CRLF and undo. Nest a list item with an empty generated pair and outdent it again. Backspace inside the pair removes both characters, while a manual or overwritten pair retains its closer. Wrap a reversed selection and align a manually typed closing brace. |
| Extra keys | Start with default, custom and deliberately empty main rows. Enable Second row, add Shift and turn the row off and back on. Check both orders. Tap each modifier once, double-tap to lock and tap to release. Combine Ctrl or Alt with Shift across rows. Hold an arrow to repeat, release to stop, and hold an opening bracket to insert its closer. Drag both strips without activating keys. Toggle the fixed wrench, switch tabs and open and close Find. Check both scroll positions, focus and selection. Revoke write access and verify symbols and commands cannot edit. |
| Line commands | In a scratch file with mixed endings, bookmark a middle line, select a reversed block ending at column zero and move it in both directions. Check bookmarks and undo. Test contractions with straight and curly apostrophes in Title Case, and decomposed accents in camelCase and snake_case. Activate Change case and open its preview in portrait and landscape, dismiss with Back, and check the keyboard, scroll and selection. With a tall landscape keyboard the header and status may temporarily collapse. Verify that quick tools share the row with the main keys and the editing caret stays visible. Preview a sort, change the order, then apply and undo once. |
| Key layouts | Start with a populated and an empty layout. Drag across rows, hide and undo, add several keys in a different order, move tools between active and inactive, scroll a long active row, disable all tools and reset each layout independently. Search the shortcut list by action and by Ctrl+G. |
| Cursor movement | Compare hardware and extra keys. Ctrl or Alt with Left/Right moves by word. Home/End moves to logical line boundaries and Ctrl+Home/End to document boundaries. Hold hardware Shift, reverse direction across the anchor, then press Escape. Check emoji, combining marks, CRLF, short lines between wrapped lines and Page Up/Down with Gboard shown and hidden. In Find and Replace, verify Ctrl+A and clipboard shortcuts affect only the focused field. |
| Selection | Hide Gboard and double-tap a word, triple-tap a line, then try Ctrl+Shift+Left and Ctrl+A. Selection should leave Gboard hidden. Drag either handle across the other with wrap on and off. Check the magnified caret against the text, hold at each edge to scroll, then release or cancel. Repeat with Gboard open. A single tap in editable text should still summon Gboard. |
| Clipboard | Copy plain text from another app, long-press a blank writable draft and choose Paste. Select a word, then Select all from the floating menu. Confirm Copy works in View and read-only documents while Cut and Paste are unavailable. |
| Joined tabs | Open the switcher with one file. Try short and long modified names, five tabs and a two-digit count. Check the neighbor, close target and fixed actions in both layout directions. With Gboard shown and hidden, drag both ways across the strip, reverse over × and release. Only a deliberate release should switch files. Verify wraparound and repeat with the strip hidden and animations disabled. |
| Blank editor | Launch with no recovery or pending external open. Verify Gboard and a single “Start typing…” prompt at line 1, column 1. Type and undo in wrapped and unwrapped drafts. Empty files in View and read-only modes must have no typing prompt. |
| Mode hints | On first writable external open, check “Tap to edit” under the pencil. Use a Markdown file first to check the combined Reader hint. Open another file before timeout and verify no stale message. |
| Settings index | Check two groups of four categories. Scroll the index at 200% scale, open Advanced, recreate the activity and return with Back. Verify the previous position and repeat with the toolbar arrow. Confirm that Keyboard opens key customization and Advanced opens the Terminal CLI instructions. |
| Settings previews and panes | Change the Appearance font, size and theme. Check the syntax sample, gutter and current line. Choose an independent Reader theme and change its size and spacing. Resize across 720 dp and confirm the category and detail remain usable with separate scrolling on wide screens. |
| Settings search | Scroll the index, open Search and check keyboard focus, four suggestions, Clear and the no-match state. Try zoom, CRLF, backup and physical keyboard. Open a result, change a value, recreate and go Back twice. Check the refreshed value, query and both scroll positions. Reopen Search with an empty field. The TextoSettings log reports query-to-pre-draw p95 for 40 inputs in EditorSettingsInstrumentedTest. |
| Advanced and Tips | Enable Fullscreen and Keep screen on. Check transient system bars, header, editor status, extra keys and keyboard insets. Reverse both choices. Search for Tips, filter by bookmark and Shift, then hold the version in About and check the copied build number. |
| Terminal CLI | On a disposable emulator, check Termux first, then select ADB shell and recreate. Compare location, script and all five example copies as plain text. Check the horizontal preview, session alias, fallback path, update, removal and expandable storage help. Never paste or execute the script during verification. Run BugFixesVerificationInstrumentedTest#testTerminalCliIntegration for synthetic file and directory intents. |
| About and notices | Check the version and build against the installed APK. Try both long-press and the accessibility copy action. Verify no reset, no Beta badge on stable versions and no clipped credit at 200% font scale. With networking off, search for ropey, Apache-2.0 and a copyright holder. Open a notice, rotate and dismiss it. Check that the filter survives. |
| Category resets | On a disposable install, customize both key rows, disable the tab strip and choose a separate Reader theme. Open Keyboard → Reset to defaults and cancel. Verify both layouts survive. Confirm the reset, reopen Settings and check the default keys, unchanged strip and Reader choices. Reset Files and recovery and verify recent entries, positions and private drafts remain. Check that About has no reset. |
| Shared preferences | Change Word wrap and Line numbers in overflow. Visit Editor settings, reverse both using the row labels and return. Check overflow, canvas, backward selection and reading position. Toggle Fullscreen and verify the header and status insets with Gboard shown and hidden. Change the Reader theme independently and restore Follow editor. |
| Overflow | With Gboard open and closed, try New, Find, Replace and Go to line. Keep a backward selection across an emoji while toggling wrap and line numbers. Verify both changes persist, the menu remains open and Back or an outside tap dismisses it. At 200% font scale scroll to Settings. Check document format access with the status bar hidden. |
| Header modes | Tap the lock to inspect copy instructions. Hold the mode icon in Edit and View on a writable Markdown file. Closing Reader should restore the original mode without a second toggle. |
| Tab state | Make a backward selection across an emoji. Scroll the caret offscreen, switch tabs, change wrap or font size and reopen the first URI externally. Check the same mode, moving end, top passage and undo history. Repeat with Find open and Gboard visible, then dismissed. Hold Delete and switch writable tabs before the long-press timeout, then repeat while Delete is repeating. Release on the second tab. Late input from the old tab must have no effect. |
| Opening and access | With Open in View enabled, create a draft in Edit and open a writable file in View. Edit the file, switch to View and explicitly save. Revoke write access with another edit pending and resume. Confirm the tab locks and retains the unsaved edit. |
| Close | Close an untouched empty draft silently. Require Save As for shared text, whitespace and edits erased back to empty, including after recovery. Cancel and verify undo still works. |
| Saving | Try Ctrl+S from the keyboard and extra keys. Check Ctrl+Shift+S preserves the extension. Rotate during a close prompt, cancel the picker and save again. Verify one write, no early success, and no unintended close. Change only the line ending during a pending save and check the tab stays modified. |
| Conflicts | Replace an open file externally with a same-length file. Save, rotate at the prompt, change it externally again, then choose Overwrite. Require a second confirmation. Verify Cancel leaves both versions intact, Save a copy uses a different destination, and the next save after Overwrite succeeds without prompting. Repeat after draft recovery, deletion and grant loss. |
| Reload | Check that Reload appears before Settings only for file-backed tabs. Reload a changed file, then reopen with a different encoding. While edits are pending, cancel and check undo. Remove the file before Discard and reopen, restore it and retry. Verify only the successful read replaces the buffer and draft. Type during a delayed read. On protected files check Save a copy stops the reopen. |
| Recovery | Edit, wait for draft publication, force-stop and cold launch. Check text, cursor, active tab and reordered tabs. Confirm the source stayed unchanged. Repeat with a large inactive tab. |
| Recovery feedback | Confirm the snapshot time stays fixed when moving the caret. Interrupt the next publication before the manifest rename and restart. Check the restored filename, time, unsaved state and Details. With Gboard visible and dismissed, verify the amber warning survives tab changes and dismissing the restored message. Private Retry must preserve source bytes and dirty state. |
| Save feedback | Stall a provider, type and release the write. Check progress, the unsaved dot and the newer edits message. Retry an encoding failure after correcting the format. Check the brief checkmark only after confirmed success. On storage full, inspect Details. Revoke write access and check the lock, Save a copy guidance and absence of Retry. |
| Document format | Narrow the editor until the format controls collapse. Check that Mixed stays visible. Hide the status bar and open Document format from overflow. Search syntax by extension, choose Plain Text and return to Auto-detect without marking the file modified. |
| Encoding | Choose an encoding and dismiss before applying. Confirm no change. Reopen a file with unsaved edits and check the reload prompt. Convert a draft to UTF-16 LE and verify the BOM after explicit save. Reject Windows-1252 for emoji. Change new-document defaults and confirm existing tabs and recovered drafts retain their formats. |
| File info | Open from overflow with the keyboard shown and hidden. Expand by tapping or swiping and collapse both ways. Dismiss and check selection, viewport and keyboard. Compare stored bytes and source modification time with the private snapshot after unsaved edits and a failed draft write. Check a restored draft, a read-only file and an inactive tab with an opaque URI. |
| Line endings | Paste LF into a CRLF document. Cancel normalization and verify exact bytes after save. Confirm normalization, undo and redo with a backward selection. Type during a large conversion and check that the later edit survives. Disable conversion in View and read-only modes. |
| Files | Exercise external View mode, shared Unicode, read-only documents, revoked grants and failed writes. Compare saved bytes including encoding and line endings. An edit during save must stay dirty. |
| Search | Change queries rapidly, close Find and switch tabs during a scan. Check invalid regexes, shorter replacements, captures beyond the highlight limit, one-step undo and concurrent edits. |
| Bookmarks | Hold a line number or continuation gutter, then check that the caret and selection are unchanged. Try quick tap, tap again, drag and cancel. In Go to Line open Bookmarks, add the current line, jump and remove in View and Edit. Verify bounded excerpts for a giant line, gutter dots and lavender track ticks. |
| Edge navigation | Scroll a 500,000-line log and a wrapped CSV. Try right, left and disabled under Tabs and navigation. Verify Back gestures, gutter selection and horizontal pans near the handle. A fast drag shows the physical line, total and percentage. Slow down or hold for a bounded excerpt. Check release, cancellation, unchanged selection and status with the keyboard open and closed. |
| Reading position | Jump at least one viewport by scrubber, search, bookmark and Go to Line. Tap Return within 4.5 seconds and verify the previous viewport without moving the caret. Switch tabs or edit to invalidate Return. Pan across an unwrapped long line and check the horizontal indicator fades. |
| Bookmark lifetime | Insert and delete before a mark, move a block within one undo group, delete an entire marked line and use undo and redo. Switch tabs, rotate and restore the private session. A bookmark-only change must preserve dirty state, source bytes and private text timestamp. An identical reload keeps marks and unrelated text clears them. |
| Wrapped lines | In Tabs and navigation compare Automatic, Plain, Alternating bands and Continuation arrows on prose and a CSV with a quoted newline. Automatic bands start at an average of two rows per physical line. Check line numbers, unchanged wrapping width and hidden gutter arrows. |
| Editor cues | Switch whitespace, trailing spaces and indentation guides independently. Compare leading tabs, inner spaces and line endings with wrap on and off. Move the caret around nested brackets and edit one partner. Matching examines at most 8,192 Unicode scalar values per candidate. |
| Pinch zoom | With Gboard open and closed, pinch the canvas and verify the size indicator disappears after a pause. Tap Reset and compare the size with Appearance. Verify the selection and dirty state did not change. |
| Resizing | Rotate a wrapped log, resize the window, then edit or switch documents during reflow. Check that the latest width wins, the same passage stays visible and the caret does not move. Repeat with Gboard open and closed. |
| Horizontal scrolling | Pan across a million-character line with a selection spanning several lines. Check whitespace, tokens and the final columns. Lines over 64 KiB including their delimiter render as plain text. The lexer restarts on the next line. |
| Rendering | Jump far into a large file, scroll and edit with wrap on and off. Check gutter, status, selection and stale syntax after a tab or language change. |
| Reader | Open Markdown offline with valid and invalid Mermaid blocks. Expect one diagram and one inline error, with no duplicate after the article. Check the 5 MiB limit, reader theme and return to editing. |

Source comparisons use local device and inode, byte count and timestamps, or provider document ID, size and modification time when supplied. Missing or invalid provider fields and older draft manifests may leave the prior version unknown. Test against a stream-only provider as well as a document provider. These checks cannot detect all external edits or guarantee atomic provider writes. A provider can still change after the last check or fail after truncation.

For release changes, build debug and release in both orders. Check the packaged `libeditor_core.so` for each ABI against the intended Cargo profile, including universal APKs. Check JNI exports, 16 KiB alignment and exercise the minified build on a disposable device.

## Large-file benchmarks

Use the Android debug harness with optimized Rust. Reinstall both debug APKs using the steps above after this build. Release and debug native outputs are separate.

```sh
./gradlew -PoptimizedRust=true assembleDebug assembleDebugAndroidTest assembleRelease
```

In the same shell with the updated APKs installed, run the matrix and inspect the tags for this run.

```sh
pkg=xyz.kalalokia.texto
classes="$pkg.FilePerformanceTest,$pkg.SearchPerformanceTest,$pkg.SearchSafetyTest,$pkg.SyntaxPerformanceTest"
adb -s "${ANDROID_SERIAL:?Set the disposable emulator serial}" shell am instrument -w -e largeFiles true -e class "$classes" "$runner"
adb -s "$ANDROID_SERIAL" logcat -d -s TextoBench SearchBench SyntaxBench
```

- **Files** use local cache files with 1,000-byte ASCII lines including LF. Caches may be warm. Open ends at the first matching draw callback. Save ends when polling observes the clean revision. The test verifies the complete saved bytes.
- **File info statistics** uses the same LF fixture. Expand the sheet to request words and grapheme counts. The detached statistics test times counting with a concurrent live edit and verifies rejection of the outdated result. The timing excludes sheet rendering. Check cached display latency and scrolling separately on hardware.
- **Line-ending conversion** uses a detached copy of the same LF fixture. The test inserts text in the live document and rejects publication against the older revision. The `TextoBench` log includes elapsed time and the insert duration. These timings exclude drawing and do not measure scroll smoothness.
- **Search** measures native work through JNI separately from Find UI latency. A marker at EOF exercises a rare match. For the same literal query, `scan` and `prepare` measure search and private replacement preparation with examples in milliseconds. `publishUs` measures only the verified buffer swap in microseconds. No dialog or user decision time is included. Exclude run 0 as warm-up. Literal search timings do not predict worst-case regex cancellation.
- **Syntax** uses 500,000 lines of 200 bytes each. A language change clears lexer state before navigation. Add `-e mixed true` to skip settling before scrolling. Frame intervals and time spent drawing measure different things.

Rebuild without the property to return to normal debug Rust. For comparisons, hold the device, profile and fixture constant and report variation across repeated runs.

For the line tool regressions, run the following on the disposable emulator with optimized Rust.

```sh
adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e largeFiles true -e class xyz.kalalokia.texto.ExtraKeysTest "$runner"
```

The large fixture contains 50 million two-byte records (100 MB). Trim should finish without creating an undo entry, and Sort should reject the range without changing the document. The rapid Tab test dispatches both presses before the first edit can publish, then undoes them separately.

Tools that index lines accept up to 131,072 lines and 8 MiB of input. Delete checks only the line count. Streaming transformations use at most 2 MiB per input line and 32 MiB of replacement text from the first changed line. These are tool limits, independent of the size of the open file.

For the five-tab interaction benchmark, use the same optimized APKs and disposable emulator.

```sh
adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e largeFiles true -e class xyz.kalalokia.texto.InteractionPerformanceTest "$runner"
adb -s "$ANDROID_SERIAL" logcat -d -s InteractionBench
```

For a two-row run use a portrait phone with the software keyboard enabled and add `-e twoRows true` to the instrumentation command. This temporarily uses both default layouts, checks button identity across typing, and adds a `keyScroll` series alternating the main row between its start and a 32 dp offset. The same run records the first wrench expansion as `toolsFirst` and repeated expansions as `toolsRepeat`, closing the tools between opens. Check both against the 100 ms target. The timing covers scroll dispatch through draw, excluding touch recognition and display presentation.

Compare the 100 samples after warm-up for each action. The `tab` series selects through the tab manager. The `swipeRelease` series dispatches touch events and starts timing at release. Both stop in a callback posted from the first draw traversal with the destination tab and document bound. This measures app latency and excludes display presentation. Check wrapped layout misses separately.

See the [Phase 0 redesign baseline](performance.md) for the 18 December run, repeated scroll results and additional probes.

## Phase 6 resize measurements

Run the following after installing the optimized debug build and test APK on the disposable emulator.

```sh
adb -s "$ANDROID_SERIAL" shell am instrument -w -e largeFiles true -e class "$pkg.ModifierAndWordWrapInstrumentedTest#profileFullWrapOnResize" "$runner"
adb -s "$ANDROID_SERIAL" logcat -d -s TextoBench | grep 'resize run=' | tail -6
```

The test alternates 1,080 and 1,920 px widths over 500,000 ASCII records of 200 bytes each including LF. It checks the reading anchor and compares the resulting row counts with a fresh layout after each resize. The first call warms up the test. Times below are medians and ranges in milliseconds for five calls on the Pixel 9a API 37 emulator using optimized Rust. The UI column measures the editor layout call. Ready time includes dispatch and polling for the new width, with a 1 ms sleep between polls. Neither includes display presentation.

| Implementation | UI call | Layout ready |
| --- | ---: | ---: |
| Synchronous | 15.423 (14.952–15.481) | 15.596 (15.121–16.008) |
| Background resize, first run | 0.084 (0.075–0.090) | 15.697 (15.445–15.897) |
| Background resize, final build | 0.084 (0.078–0.127) | 15.051 (14.075–16.228) |

The synchronous run used a quarter-row offset because the previous code rounded the exact line boundary down by one line. The background run includes the rounding fix and uses the exact boundary. Documents with at least 1,000,000 UTF-16 units or 50,000 logical lines keep their current layout during a width change. Initial layout and small resizes remain synchronous.

The final build also ran `SyntaxPerformanceTest` with `largeFiles=true` on the 100 MB Rust fixture. Mixed runs set `mixed=true` to allow draft work during scrolling. Each series is one process with five timed events per mode after warm-up and 360 scrolling intervals per mode. Values are milliseconds except the interval count. These emulator checks have fewer samples than Phase 0 and cannot establish physical 60 or 120 Hz performance.

| Series | Wrap | Jump to 500,000 | Edit at start | Draw p95 | Interval p95 | Over 25 ms | Worst interval |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Settled | Off | 18.49 (16.91–22.64) | 16.37 (6.94–20.49) | 2.28 | 16.67 | 0 | 16.67 |
| Settled | On | 16.67 (16.17–22.62) | 15.13 (14.79–16.68) | 0.53 | 16.67 | 0 | 16.67 |
| Mixed | Off | 19.21 (18.10–20.18) | 16.20 (15.42–21.33) | 4.84 | 16.67 | 1 | 33.33 |
| Mixed | On | 17.16 (8.32–19.95) | 17.38 (10.18–19.61) | 0.63 | 16.67 | 1 | 33.33 |
| Mixed repeat | Off | 16.47 (15.25–21.25) | 17.22 (13.56–34.25) | 2.33 | 16.67 | 0 | 16.67 |
| Mixed repeat | On | 16.33 (14.59–21.24) | 15.84 (13.41–25.66) | 0.61 | 16.67 | 0 | 16.67 |

After adding the canvas cues, a mixed run on the same Rust fixture measured a 16.67 ms p95 frame interval in both modes. Of 360 intervals per mode, two unwrapped intervals exceeded 25 ms (worst 33.33 ms) and none wrapped (worst 16.67 ms). Draw p95 was 4.62 ms unwrapped and 0.65 ms wrapped. Median jump time was 19.06 ms (16.60–21.31) unwrapped and 15.13 ms (12.42–17.58) wrapped. A wrapped edit at the start took 15.62 ms (7.53–17.38). These timings cover the log fixture. The CSV tests check rendering separately.

### Bookmark rendering

Run `SyntaxPerformanceTest` with `-e largeFiles true -e mixed true -e bookmarks true` to place 500 marks at 1,000-line intervals on the 100 MB Rust fixture. It verifies the marks after edits. The first run exceeded the slow-interval target unwrapped (9/360 over 25 ms). Repeating with marks gave 0/360 unwrapped and 1/360 wrapped. A control without marks gave 0/360 in both modes.

After merging overlapping track ticks, two further runs yielded the following results in milliseconds. Jump and edit values pool runs 1–5 from each process. Each scrolling pass measured 360 intervals per mode. This is an emulator check, with no physical refresh-rate claim.

| Wrap | Jump to 500,000 | Edit at start | Draw p95 per pass | Interval p95 | Over 25 ms | Worst interval |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Off | 16.71 (10.96–22.74) | 16.13 (11.27–30.64) | 4.54, 5.16 | 16.67 | 0/720 | 16.67 |
| On | 16.63 (6.92–22.87) | 16.45 (10.49–31.36) | 0.65, 0.44 | 16.67 | 1/720 | 33.33 |

### Edge navigation

Run `EdgeNavigationTest`, `GoToLineTest`, `SyntaxViewportTest` and `ModifierAndWordWrapInstrumentedTest` together. All 32 passed on the API 37 Pixel 9a emulator. The 500,000-line log test sends 100 moves before a frame callback. The wrapped CSV test checks the physical line, bounded preview and cancellation. Manual checks used a right drag and Return with Gboard open and a left drag after changing Settings with Gboard closed.

The optimized 100 MB mixed benchmark measured ordinary scrolling and jumps separately from the gesture checks. Each row uses five timed jumps and edits after warm-up. Times are milliseconds.

| Bookmarks | Wrap | Median jump | Median edit at start | Draw p95 |
| --- | --- | ---: | ---: | ---: |
| None | Off | 18.30 | 15.45 | 1.53 |
| None | On | 17.79 | 17.56 | 0.56 |
| 500 | Off | 19.59 | 15.79 | 1.47 |
| 500 | On | 19.63 | 18.47 | 0.61 |
| 500 repeat | Off | 18.34 | 15.14 | 1.48 |
| 500 repeat | On | 17.67 | 16.40 | 0.58 |

Each pass had 360 intervals with p95 and maximum 16.67 ms. The first wrapped jump median with marks exceeded the baseline budget against 16.82 ms. The repeat was within budget. These short emulator runs do not establish physical device frame rates.

### Phase 6 Replace All

Run `SearchPerformanceTest` with `-e largeFiles true` and optimized Rust on the disposable API 37 Pixel 9a. Each comparison below excludes one warm-up process and run 0 of each of five measured processes. The 100 MB fixture has 100 literal matches and no active bookmarks. Times are medians and ranges in milliseconds.

| Build | Replace All | Undo |
| --- | ---: | ---: |
| [Phase 0 baseline](performance.md#local-files-and-search) | 20 (19–27) | 0 (0–0) |
| Phase 5 control, `3cf1060` | 27 (26–29) | 0 (0–0) |
| Phase 6 with bookmark history, before optimization | 31 (26–38) | 0 (0–0) |
| Phase 6 with bookmark history, reusing ending counts | 20 (19–21) | 0 (0–0) |

The optimized path reuses CR, LF and CRLF counts for nonempty literal substitutions containing no CR or LF on either side. Regex, deletions and changes involving line endings still recount the result. A deletion between CR and LF can create a CRLF pair. The benchmark measures sparse literal replacements and does not establish the cost of dense regex edits. Zero means below the timer's millisecond resolution.

## Reference measurements

On 17 December 2026, commit `856388e` recorded 56 Rust, 20 JVM and 130 Android tests passing. Lint reported 0 errors and 375 warnings, including shared URI handling. The walkthrough used a development-signed minified APK. The large-file matrix ran before the last reader-only fix.

The disposable Pixel 9a emulator ran API 37, ARM64, 16 KiB pages and 60 Hz. Values below are median milliseconds over five runs after warm-up, with ranges for the repeat. The earlier column uses the same optimized native profile.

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

Scrolling covered 360 intervals per mode. The p95 interval was 16.67 ms in each. Three unwrapped and five wrapped intervals exceeded 20 ms. First draw does not imply that colors have finished rendering.

These measurements cover local files on one emulator. API 26 and 35, x86_64 execution, physical devices, 120 Hz and remote provider throughput were outside this run. A process killed before draft publication can lose recent edits. A provider failure during transfer can leave a partial destination. Long regex calls and very long lexer lines can delay cancellation.

### Tab manager and recent files

Use a disposable AVD. `TabPageTest` clears history and private drafts. Run the
normal suite first. For the larger workload, install the optimized build and run

```sh
adb -s "$SERIAL" shell am instrument -w -e largeFiles true \
  -e class xyz.kalalokia.texto.TabPageTest#managerFirstDraw \
  xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$SERIAL" logcat -d -s TextoTabs:I
```

Start in List mode at 60 Hz. The fixture opens 20 tabs including a 100 MB
local document and populates 20 recent entries. Discard the first sample of
each workload. Opening measures dispatch through the first pre-draw with rows.
Scroll and grip drag record Choreographer intervals over 360 frames per run.
The grip test checks that the model order actually changes. The late count
uses 25 ms at 60 Hz. These are app timings and exclude physical presentation.

Manually repeat with Grid and Gboard open and closed. Search for duplicate
names and parent paths. Use Back to return to the same section. Compare an
explicit pinned selection against Close others and Close saved tabs. Cancel
mid-review and verify the remaining tabs. Remove and undo a recent entry,
then clear history and verify open documents and recovery survive.

#### Phase 4 measurements

Base and rollback point `b0a37b1`. The working tree on
`codex/redesign-phase-4-tabs` was tested on a disposable Pixel 9a API 37
ARM64 emulator at 60 Hz. The debug APK used optimized Rust. The packaged
ARM64 library matched the stripped release artifact. The old dropdown has
no equivalent combined workload, so these results establish a new baseline.

| Workload | Five measured runs after warm-up | Result |
| --- | --- | --- |
| First list pre-draw | 19.152, 14.181, 17.095, 13.597, 16.291 ms | Median 16.291 ms against 100 ms |
| List scrolling | 1,800 intervals | p95 and maximum 16.666 ms, none over 25 ms |
| Grip reorder | 1,800 intervals | p95 and maximum 16.666 ms, none over 25 ms |

The first opening before warm-up took 26.087 ms. Physical devices, 120 Hz
and remote document providers still require separate verification. Older
builds can read the original draft and history fields but may drop pin and
reading position metadata when rewriting those records.

The final candidate passed 23 JVM and 190 emulator tests. Lint reported
0 errors and 245 warnings. The first full run caught equal-timestamp
Recents ordering on Undo and a Settings assertion before resume. Both
checks passed on the rerun. Manual checks included opening from Gboard,
creating a draft, pinning, selection, Grid, Recents, search, clear and Back.

## Phase 8 search and replacement

Run `SearchSafetyTest` and `SearchPerformanceTest` with `-e largeFiles true`
and optimized Rust. The disposable Pixel 9a emulator (API 37, ARM64) gave
the following results for 100 MB after one warm-up and five measured runs.
The EOF search includes the 100 ms debounce. The other rows use 100 literal
matches and exclude user decision time.

| Workload | Median | Range |
| --- | ---: | ---: |
| Find UI to EOF | 160 ms | 151–164 ms |
| Native literal scan through JNI | 19 ms | 18–22 ms |
| Prepare private replacement with examples | 20 ms | 19–22 ms |
| Publish prepared replacement through JNI | 127 µs | 116–147 µs |

The original EOF median was 146 ms. The new median was 9.6% higher and
below the 200 ms target. Publication measures the revision-checked swap.
The subsequent Find refresh and editor redraw are outside that timer.

## Phase 9 offline Reader

See the [Reader measurements](performance.md#offline-markdown-reader) for the three builds, raw
samples, limitations and comparison with the 100 ms header target. Use a
disposable, unlocked emulator. Each invocation clears private drafts.
Install the optimized universal debug and test APKs as above. Check that the
packaged native libraries match the stripped Cargo release outputs.

```sh
./gradlew -PoptimizedRust=true testDebugUnitTest assembleDebug assembleDebugAndroidTest
adb -s "${ANDROID_SERIAL:?Set the disposable emulator serial}" install -r app/build/outputs/apk/debug/app-universal-debug.apk
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
pkg=xyz.kalalokia.texto
runner=$pkg.test/androidx.test.runner.AndroidJUnitRunner
for mode in article article article article article article diagram diagram diagram diagram diagram diagram cycles; do
  adb -s "$ANDROID_SERIAL" shell am instrument -w -e readerPerf "$mode" \
    -e class "$pkg.ReaderPerformanceTest" "$runner"
done
adb -s "$ANDROID_SERIAL" logcat -d -v time -s ReaderPerf WebViewFactory
```

Check for 13 successful invocations. Drop the first article and diagram runs
separately. Each invocation starts a new process. Compare the ReaderPerf
markers with WebViewFactory in the same PID. Use the latest test file alone
on each comparison checkout. It reads private debug fields for the page
completion time and cache identity, so use unminified builds. The cycles
run waits 32 seconds, covering the former 30-second timeout and the current
15-second diagram cache. For queue and
stale-result coverage, run LatestTaskTest and
MarkdownReaderInstrumentedTest.onlyLatestReaderCanPublishAfterSwitchCloseAndReopen.

## Offline notices

Run `./gradlew :app:verifyNotices` after resolving release dependencies and fetching the locked Cargo crates. This compares the catalog against distinct Android release modules and normal Cargo dependency trees for both Android ABIs, verifies the bundled Mermaid digest, and checks for missing notice bodies or duplicate source URLs. Run `EditorSettingsInstrumentedTest` to verify the packaged asset and navigation.

Maintain [notices.json](../app/src/main/assets/notices.json) when dependencies change. Each entry references a shared body in `texts`. Preserve copyright and attribution lines. Review the actual terms when changing versions. The verification task checks the inventory and cannot determine legal completeness.

- Android entries use the release runtime module coordinates and Apache 2.0 text. Check updated POMs and packaged NOTICE files.
- Rust entries use license and copyright files in the resolved crates. Where MIT is a choice, the catalog generally includes MIT. Preserve additional Unicode and WHATWG terms. The jni-sys macros use the corresponding jni-sys repository license.
- Follow the [source build](building.md#rebuilding-offline-diagrams). Verify the generated bundle excludes ELK, then run `ReleaseReadinessTest` on old and current WebViews. Check ordinary flowcharts and local errors for unsupported diagrams. Review the upstream lockfile, actual bundled modules and attribution on updates.
- Check the [Tabler Icons attribution](https://github.com/tabler/tabler-icons/blob/main/LICENSE) when replacing the related vector resources.

## Regression cases from release testing

- Delay draft publication while typing, then retry a failed draft. Recover the latest text and confirm the source is unchanged and the editor remains dirty.
- Alternate empty and short saves in Downloads. Reopen and compare bytes after each write. Test duplicate display names, revoked grants, delayed metadata and competing external edits.
- Open the same synthetic file through two providers. After saving through one, check conflict handling in the other. Repeat with Drive when available.
- On API 26 test offline diagrams, code copy, fullscreen and extra keys with a shallow keyboard. Close Reader immediately during a large load and check cancellation. Repeat selection and teardown while checking for leaked windows.

## Recorded coverage

On 29 December 2026 the signed 1.0.0 build 2 passed the Pixel 9a upgrade check. Verify later builds independently. End-to-end Google device transfer, x86_64 runtime and an additional spoken Find pass remain open.

## Benchmarks and limits

The Android 15 optimized debug file matrix opened, edited, saved and compared every byte at 1, 10, 50 and 100 decimal MB. After one warm-up the 100 MB first matching draw was 49 ms median (44–54), save-to-clean 100 ms (85–101). These local synthetic measurements precede the final cursor-menu fix. They exclude display presentation and cloud provider latency.

The legacy Reader benchmark cancels an immediate open, reopens 5 MiB of long words, waits for content height and Find and compares all source characters after closing. Android 8 took 12,737 ms on the first candidate and 13,759 ms on the final rerun, above the 8 s target. Both preserved the source. CSS and additional word-break experiments did not establish an acceptable equivalent layout within budget. Keep this workload on the release checklist. The existing delayed progress feedback and immediate Back path remain available. Repeat on a disposable emulator with the optimized debug app and matching test APK installed.

```sh
adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e readerPerf longWords \
  -e class xyz.kalalokia.texto.ReaderPerformanceTest \
  xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
```

Android 15 and 17 logged intermittent WindowLeaked diagnostics in the system LocalFloatingToolbarPopup and RemoteFloatingToolbarPopup during rapid activity teardown. The app finishes the selection action mode on exit. Verify fast selection, typing and leaving the editor on a real phone. This remains open. No physical frame-rate, cloud durability, spoken accessibility or thermal results are implied by the emulator runs.

## Physical device checklist

Use the isolated **Texto Device Test** app for manual and performance checks. Its ID is `xyz.kalalokia.texto.device`. It uses release shrinking, optimized Rust, the local Android debug signing key, disabled backup and shell profiling. It is separate from Texto’s normal preferences and drafts. Both apps can still open the same shared files. Use disposable copies only, avoid setting a default handler and never install the instrumentation runner on a personal phone. The runner can clear private drafts.

### Prepare once

Run from the project root or the extracted kit with Python 3 and ADB. The kit includes a signed ARM64 APK and the fixtures. Skip the first two commands when using it. Building from source also requires the [build prerequisites](building.md#prerequisites). Leave at least 1 GB free for inputs, copies, recovery and traces. Use a test account for remote files. Keep the device unlocked and select a specific serial.

```sh
./gradlew --offline :app:assembleDevice
python3 tools/device-fixtures.py build/phone/fixtures
(cd build/phone/fixtures && shasum -a 256 -c SHA256SUMS)
adb devices -l
```

Skip generation if the folder already exists and its checksums pass. The generator refuses an existing directory. The 15 files total about 179 MiB. Use the universal APK for an x86_64 emulator or an ARM64 phone if you do not need the smaller split. Check the device list before installing. Keep the same signing key for updates.

```sh
export ANDROID_SERIAL='replace-with-test-serial'
adb -s "$ANDROID_SERIAL" shell getprop ro.product.cpu.abilist
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/device/app-arm64-v8a-device.apk
folder="/sdcard/Download/Texto-$(date +%Y%m%d-%H%M%S)"
adb -s "$ANDROID_SERIAL" shell mkdir "$folder" &&
  adb -s "$ANDROID_SERIAL" push build/phone/fixtures/. "$folder/"
```

If the Downloads picker misses files after the push, ask Android to index the generated files, then reopen the picker.

```sh
for file in build/phone/fixtures/*; do
  adb -s "$ANDROID_SERIAL" shell am broadcast --user 0 \
    -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d "file:///storage/emulated/0/Download/${folder##*/}/${file##*/}"
done
```

Open files through the Android picker. No all-files grant is needed for these tests. A file named `readonly.txt` is only a sample. To exercise write protection use an actual read-only provider grant. Never grant access to personal files for this exercise.

### Capture a comparable run

Record the APK hash, Android build, phone model, RAM, keyboard and WebView versions, display scale, refresh mode, battery saver state and temperature. Use the same device, brightness and power conditions for comparisons. Let it cool between runs. Use an idle blank draft for startup, with the device awake. The startup command force-stops only the device-test package before each launch. Allow published drafts to finish first.

```sh
python3 tools/device-capture.py "$ANDROID_SERIAL" startup build/phone/cold
python3 tools/device-capture.py "$ANDROID_SERIAL" capture build/phone/scroll60
python3 tools/device-capture.py "$ANDROID_SERIAL" capture build/phone/scroll120
```

Use a fresh output folder per scenario. Startup reports Android's `am start -W` TotalTime for five process starts, excluding any guarantee that a document is already drawn. For scrolling, warm up once. Open the same log, return to the same passage, dismiss the keyboard, then press Enter at each prompt. Perform the same sequence of flings during each ten-second capture. Repeat with wrap, highlighting and a pending draft. Keep all five passes. Use `--runs 1 --seconds 5` for a quick recording check.

Each pass records display information, app memory and the recent gfxinfo frame buffer. Its app-frame summary excludes flagged frames and incomplete timestamps. It cannot measure touch-to-display latency or replace a presentation trace. On Android 10+ the script requests Perfetto, adding FrameTimeline on Android 12+. Confirm the trace includes actual app frames and the intended refresh rate. Dynamic refresh may drop below the configured maximum. For a 60 Hz panel a frame takes 16.67 ms, for 120 Hz it takes 8.33 ms. Compare presented deadlines, missed frames, p95 and worst stalls per pass. Keep traces private because they can contain system activity and process names. Do not infer a hardware pass from emulator results.

### Session checklist

| ID | Exercise | Evidence to record |
| --- | --- | --- |
| D1–D2 | Five cold starts, then five opens each of 1, 10, 50 and 100 MB from local storage | Record median and range. Aim for under 500 ms startup and under one second to the first matching document frame. Measure file selection to visible text separately from startup. |
| D3–D4 | Scroll the 500,000-line log, wrapped CSV and one-line JSON at each supported rate | Keep traces, check blank frames, scrubber, Back edges, jumps and pinch. |
| D5 | Gboard correction, emoji, composing text, smart lists and pairs, extra keys, Bluetooth shortcuts if available | Verify cursor and Undo, tap latency, keyboard shown and hidden, portrait and landscape. Repeat with a second IME if available. |
| D6–D7 | Search TEXTOTARGET in 100MB.log, scope a search, replace all, undo once and switch highlighting while scrolling | Expect 100 full-file hits. No stale results, text loss or input freeze. |
| D8–D10 | Cycle five tabs and Reader 20 times, then idle and use the app for 30 minutes | Compare memory before, after and idle. Record keyboard responsiveness, battery and thermal changes. Check the small diagram offline and compare article.md with long.md. |
| D11–D15 | Downloads and authorized cloud provider, offline save, revoked write access, external changes and Save a copy | Compare bytes and dirty state. Cancel and retry a conflict. Verify previous bytes survive failure, including mixed endings, UTF-16 and Windows-1252. |
| D16–D18 | Edit a copy, wait for the private recovery timestamp, then test force-stop, reboot and background eviction separately | Verify last published text, tab order, active position and unchanged source. Do not expect unpublished keystrokes after process death. |
| D19–D20 | Open synthetic shares, email attachments and removable storage when available | Verify View mode, read-only restrictions, missing media handling and retry. |
| Accessibility | TalkBack, 200% text, contrast, cutouts, split screen and one-handed gestures | Listen for the selected format, syntax and resize labels. Check focus order, clipping, selection handles and floating toolbar dismissal during rapid exit. |

Mark unavailable hardware or providers as untested. Stop and preserve the failing copies on any text loss, unexpected write, crash or ANR. Keep measurements and the exact reproduction sequence together. The [regression guide](verification.md) has additional cases. Remove only the synthetic folder and isolated app when finished, after preserving results.

### P7.1 spoken accessibility and selection toolbar

Use a synthetic draft in Texto Device Test. Include repeated words for Find, a
line containing an emoji, and enough text to select more than one word.

1. With TalkBack on, navigate the editor controls by swiping. Open Document
   format and Syntax. Listen for the current choice and its selected state.
   Search for a repeated word, activate **Show results**, then check that TalkBack
   announces **Expand results** and **Shrink results** in the corresponding
   states. Check that Back returns focus to a useful control. Record any
   missing or ambiguous announcement and the device's TalkBack version.
2. Restore the original TalkBack setting for the toolbar pass. With Gboard
   shown, select a word to open the floating toolbar. Type a character and
   verify that the toolbar dismisses, the selection is replaced once, and Undo
   restores the text. Repeat with the keyboard hidden. Select again and leave
   the editor quickly with Back, then reopen the draft. Check for a lingering
   toolbar, lost edits or a blocked selection. Repeat several times in each
   keyboard state.
3. Inspect logs from the test window for the isolated app. Record visible
   failures separately from `WindowLeaked` diagnostics. Match any diagnostic
   to the preceding interaction and check whether the stack starts at Android's
   `LocalFloatingToolbarPopup` or `RemoteFloatingToolbarPopup`.
