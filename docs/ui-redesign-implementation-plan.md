# Texto UI redesign implementation plan

Planning only · Reviewed against source `6056454` and the [approved UI specification](ui-redesign.md). The specification owns product behavior. This plan proposes delivery order, engineering choices and acceptance targets. The [verification guide](verification.md) owns build and benchmark commands.

**Start by measuring the current app, then protect edits and tab state.** The first visible milestone is a single-row joined header on the existing editor. The first end-to-end milestone is switching, saving, closing and recovering several files through the new header and tab manager. Both must work while the keyboard is open and a large document is loading.

Keep Kotlin Views, XML, the custom Canvas, Rust/Ropey and the existing offline Reader. Extract small, testable decisions from `MainActivity` as each feature changes. Keep one live editor and one owner for each document. Avoid a framework migration, a second editor for previews or a broad activity rewrite.

## What the code review changes about the order

| Current behavior in source | Consequence for delivery |
| --- | --- |
| [TabManager.checkCloseAction](../app/src/main/java/xyz/kalalokia/texto/data/TabManager.kt) tests whitespace before protecting untitled edits. [Document::from_text](../core-rs/src/document.rs) also starts with a clean flag, including for shared text. | A user can type, erase everything and close silently. Protect edited drafts and unsaved incoming text before adding batch close. |
| [Tab](../app/src/main/java/xyz/kalalokia/texto/data/Tab.kt) holds one cursor and pixel offsets. [MainActivity](../app/src/main/java/xyz/kalalokia/texto/ui/MainActivity.kt) applies opening defaults even to an existing URI. [InputConnectionImpl](../app/src/main/java/xyz/kalalokia/texto/editor/InputConnectionImpl.kt) reads the view’s current document and several mutations only check native read-only state. | Give each tab its own mode and selection. Reject late keyboard edits after a switch or mode change. |
| Save already uses a detached snapshot and checks the file version. Shortcut handlers can report “Saved” before completion. [DraftStore](../app/src/main/java/xyz/kalalokia/texto/data/DraftStore.kt) timestamps metadata writes and reports failures by toast. | Reuse the safe write path. Add conflict checks and authoritative outcomes before adding feedback, File info and new close actions. |
| [EditorView.onTextOrSelectionChanged](../app/src/main/java/xyz/kalalokia/texto/editor/EditorView.kt) invokes the modification listener even for movement. Header updates remove and re-add views. [TabsAdapter](../app/src/main/java/xyz/kalalokia/texto/ui/TabsAdapter.kt) can query providers during row binding. | Separate caret, content and layout updates before adding gestures, previews or statistics. Move provider work out of list binding. |
| [BufferUtils](../core-rs/src/buffer.rs) reports UTF-16 columns. Wrapped drawing can fetch whole logical lines. IME extracted text requests the entire document. [Ending conversion](../core-rs/src/document.rs) builds full strings synchronously. | Establish bounded reads and a common user-facing position model before adding large-file navigation and editing commands. |
| [Search](../core-rs/src/search.rs) already scans snapshots and prepares an undoable replacement. The UI requests 1,000 hits and publishes a completed batch immediately. | Keep this engine. Separate navigation, exact preview and confirmed publication. |
| [SettingsStore](../app/src/main/java/xyz/kalalokia/texto/data/SettingsStore.kt) stores a comma-separated key row and defaults the strip to off. Some stored preferences, including new-file format defaults, lack editor wiring. | Migrate existing choices with each feature. Only expose controls when they affect the running app. |

## How to read the performance gates

These are **proposed targets**, pending a fresh baseline. Apply the following gates in every phase, plus the phase-specific targets below.

- **Responsiveness.** Aim for the next frame for local input. At 60 and 120 Hz the frame intervals are 16.67 and 8.33 ms. For steady scrolling and dragging, target p95 frame interval within one refresh period plus 5% timing tolerance and fewer than 2% of intervals over 1.5 periods. Measure draw duration separately. Target p95 input to first matching draw within two refresh periods for typing and caret motion. Measure from app receipt of input. Report missed frames and worst stalls alongside percentiles.
- **Large files.** Keep median local 100 MB open to first matching document draw under 1 second. The relative gate below also applies, even far below one second. Separate cold launch, local warm-cache open, active draft recovery and provider delays. Record first usable text separately from completed highlighting.
- **Regression budget.** Compare with both the original baseline and the previous accepted phase on identical hardware, fixtures, refresh rate and build profile. Investigate a median slowdown above 10% and 2 ms, p95 frame regressions of a refresh period, peak memory growth above 10% or per-ABI release APK growth above 5%. Repeat suspect runs. Block progression on reproducible unexplained regressions, unbounded memory growth, UI freezes, data loss or stale writes. Track small cumulative changes against the original baseline.
- **Measurement.** Use one warm-up and at least five measured runs per timed workload, reporting median and range. Use at least 360 intervals per continuous gesture and 100 events for input percentiles. Compare memory in fresh processes, including native memory. Use a disposable emulator for repeatable checks and suitable test hardware at verified refresh rates for frame-rate sign-off. Mark unavailable coverage as pending.

## Delivery phases

Each phase can span several independently reviewable changes. Pair each feature with its preferences, accessibility behavior and tests. Keep unfinished entry points hidden. The sequence below is the recommended merge order.

### 0. Establish the baseline

**Work.** On a separate implementation branch, check the toolchain and test target. Follow [routine checks](verification.md#routine-checks) and the [large-file matrix](verification.md#large-file-benchmarks). Confirm the APK contains the intended optimized Rust library. Record commit, device, API, ABI, refresh rate, keyboard, build profile, fixture and cache state. The December measurements are historical context.

**Regression checks.** Run Rust tests and Clippy, JVM tests, lint, Android instrumentation and an editor walkthrough. Instrumentation clears private drafts. Use synthetic data on a verified disposable target. Capture existing failures separately. Add repeatable scenarios for a small note, a wrapped CSV, a very long single line, mixed endings, Unicode, five tabs, a slow provider and the gallery’s `Orchid.md` example.

**Performance targets.** Record open, save, Find, Replace All, undo, wrap, jump, scroll and active-first recovery using `FilePerformanceTest`, `SearchPerformanceTest`, `SearchSafetyTest` and `SyntaxPerformanceTest`. Run settled and mixed workloads. Add missing cold start, input latency, tab switch, memory and APK measurements. Identify any missed global targets with a trace and assign them to a phase before proceeding.

### 1. Protect drafts, mode and input ownership

**Work.** Start with a small close-policy change and tests. Then use the existing tab ID and document generation to track per-tab mode, selection anchor and moving end, and a logical viewport anchor that survives reflow. Separate caret movement from text and format changes in editor callbacks. Preserve position-only recovery updates. Persist mode and position with backward-compatible defaults. Reuse this anchor for Recents in phase 4.

Resolve existing tabs before applying opening preferences. New external opens start in View, new drafts in Edit. Recheck grants on resume. Share permission checks across the IME, clipboard, commands, accessibility, format changes and replacement. Writable View can save pending edits. Invalidate stale input connections when their document or editing session changes.

**Regression checks.** Extend `TabManagerInstrumentedTest`, `EditorTabsInstrumentedTest`, `EditorEditingInstrumentedTest` and `EditorPadDeepQAInstrumentedTest`. Compare untouched empty, typed then erased, edited whitespace, shared content and restored drafts. Test duplicate external opens, reversed selections, undo after switching, Gboard composition, revoked access and a delayed commit from the previous tab. Preserve UTF-16 at Android and JNI boundaries.

**Performance targets.** Decide close eligibility from tracked state without scanning the buffer. A caret move must cause zero header rebuilds, text snapshot rewrites or new searches for an unchanged query and revision. Preserve baseline typing latency and active-first restore with a 100 MB inactive tab.

### 2. Make save, reload and recovery outcomes reliable

**Work.** Extend [FileTasks](../app/src/main/java/xyz/kalalokia/texto/core/FileTasks.kt), [DocumentFiles](../app/src/main/java/xyz/kalalokia/texto/core/DocumentFiles.kt) and the existing draft writer. First unify shortcuts, picker results, close prompts and completion handling. Next capture available source identity and version metadata at open and successful save. Recheck before committing a write and again after conflict confirmation. Treat unreliable provider metadata as unknown. Never promise atomic provider writes.

Stage reload and encoding reopen before swapping documents. Preserve the old buffer on failure. Save a copy must use a different writable destination, protect other open tabs and retain history in the same tab. Only a matching tab, document generation, revision and format can clear dirty state or finish closing. Persist the last successful private **text** publication time separately from metadata. Add durable warning, details, Retry, restored-draft and save feedback states. Preserve legacy manifests and payloads.

**Regression checks.** Extend `FileOperationsTest`, `ProviderIoTest` and `DraftPersistenceInstrumentedTest`. Inject disk full, broken pipe, changed or missing source, revoked grant, picker cancellation, repeated conflicts and failed reload. Edit during save or reload, rotate during confirmation, close and reopen the same URI, interrupt publication and restart. Assert exact saved bytes, retained newer edits, no repeated operation, no resurrection after discard and no success signal before completion.

**Performance targets.** Keep the 500 ms idle debounce, immediate outgoing-tab capture and active-first recovery. Keep one pending draft per tab and zero payload rewrites for metadata-only changes. No provider calls, encoding or sync waits on the UI thread. Keep local 100 MB save-to-clean and recovery within the regression budget. Verify typing while a provider is deliberately stalled.

### 3. Deliver the first visible editor milestone

**Work.** Apply semantic colors to the canvas, system bars, controls and dialogs. Support Follow System, optional system-dark AMOLED and fixed palettes. Establish shared insets, focus, motion, temporary feedback and Back handling. Replace the 14-character cutoff and whole-bar fling detector with measured joined tabs, a blended edge, partial neighbor and fixed count, mode or lock, and overflow controls. Keep the count reachable with one file. Commit a switch only on release. Keep the existing switcher reachable until phase 4.

Wire the quiet blank editor, compact mode hints, Reader holds in both writable modes, hybrid overflow and phase 2 prompts. Save actions stay in editor overflow and supported shortcuts. Preserve the compact right-aligned status and existing docked controls. Add later menu items with their features. Establish the Settings category navigation and shared preference bindings here, keeping existing controls reachable during migration.

**Regression checks.** Test a single file, five files, multi-digit counts, short and long modified names, hidden strip, both swipe directions with wraparound, drag reversal, cancellation over × and touches on fixed controls. Exercise actual touch events with keyboard open and closed. Check lock details, Markdown hold consumption, theme changes during selection, reduced motion, RTL, TalkBack and 100–200% interface scaling.

**Performance targets.** During a drag translate the tab visuals only, with zero document binds, draft flushes or editor reflows before release. For already laid-out tabs, target first destination text within two frames of release. Measure wrapped layout misses separately. Keep the roughly 150 ms settling animation independent of input readiness. Preserve cold-start and 100 MB open budgets.

### 4. Complete the tab manager, Recents and file search

**Work.** Replace the dropdown with the top-entry full page. Deliver List first, then Grid, the square draft button, pinned groups, drag and accessible reorder, multi-select, safe batch review, Undo and Reopen last closed. Use one order for the manager and header. Extend [RecentFilesStore](../app/src/main/java/xyz/kalalokia/texto/data/RecentFilesStore.kt) with optional logical positions, removal and history controls. Keep the 20-entry cap. Add dedicated name and path search. Resolve trustworthy locations off-thread and request bounded previews only for visible cards.

**Regression checks.** Verify pinned exclusions versus explicit selections, mixed pinning, close cancellation or failure midway, a file edited during review, closing the last tab, duplicate names, missing sources and restart with a pinned active tab. Check Back through Search, selection and manager. Undo removal must restore the position. Clearing history must leave open tabs and drafts intact. Never reopen discarded edits.

**Performance targets.** Target first usable list within 100 ms with 20 open tabs and 20 recents, including a 100 MB tab. Show cached information immediately with slow providers. Zero provider calls in row binding and zero full-document previews. Keep reorder and list scrolling within frame targets. Batch close must yield to input between decisions.

### 5. Establish text positions, formats and File info

**Work.** First define shared conversions between UTF-16 offsets, logical lines, grapheme insertion columns and visual rows. Reuse them for status, selections, Go to Line preview, bookmarks and tools. Keep an ASCII fast path and test Unicode boundaries across rope chunks. Bound IME and accessibility text windows while preserving absolute offsets and composition. Validate these windows with the existing extracted-text and Gboard tests before changing their use in the editor.

Then wire compact status fallback, the hidden-bar Document format route, encoding reopen versus conversion, Mixed confirmation, searchable syntax and manual overrides. Reuse existing BOM and mixed flags. Keep them correct through paste, edits, conversion and undo. Move expensive conversion to a detached result with validated publication. Add expandable, informational File info with lazy counts and separately sourced file and recovery metadata. Apply new-file defaults only to fresh documents.

**Regression checks.** Extend Rust buffer, document and I/O tests plus `NativeLibInstrumentedTest`, `EditorSyntaxInstrumentedTest` and `ReleaseReadinessTest`. Check empty text, final newline, CR/LF/CRLF, tabs, emoji sequences, combining marks, Hindi, Malayalam, RTL and selection ending at the next line’s start. Test invalid `line:col`, preview cancellation, Mixed normalization and undo, byte-exact round trips, unsupported encoding and stale statistics. Check TalkBack and real keyboard suggestions.

**Performance targets.** No full-buffer copies for passive IME queries, selection counts or accessibility. Display cached File info within 100 ms and compute expensive counts only on demand. Keep typing and scrolling within global targets during a 100 MB count or conversion. Reject stale results without delaying input.

### 6. Improve the canvas and large-file navigation

**Work.** Keep [SyntaxViewport](../app/src/main/java/xyz/kalalokia/texto/editor/SyntaxViewport.kt) and immediate plain-text drawing. Bound long-line reads, reuse incremental wrap patches and profile full layout after width changes. If full layout exceeds the frame budget, compute it off-thread with a revision and width check, retaining the logical reading anchor. Add wrapped CSV bands or arrows, optional guides and whitespace, bracket cues, zoom feedback, gutter bookmarks, left or right scrubber, horizontal indicator and return after substantial jumps.

**Regression checks.** Extend `ViewportMathTest`, `SyntaxViewportTest` and `ModifierAndWordWrapInstrumentedTest`. Compare incremental and full layout after edits, rotation and resizing. Scrub a wrapped CSV and a 500,000-line log. Check Android Back edges, gutter selection, slow excerpts, fast drags, cancellation and an unchanged caret. Verify bookmark movement, deletion, undo, session recovery and invalidation on unrelated reloads.

**Performance targets.** Meet the frame targets with wrap on and off, including ongoing syntax and draft work. Keep jump-to-draw and wrapped edit at the start within the baseline budget. Coalesce scrub targets to at most one visual update per frame. Request only a bounded excerpt on slow drag or hold. No per-frame full scan, whole giant-line copy or per-bookmark JNI loop.

### 7. Unify keyboard commands, selection and tools

**Work.** Route hardware, extra keys and tools through shared commands. Preserve Android selection and clipboard actions. Add precise handles, magnification, autoscroll, Shift, selection extension, word and page motion. Extend the existing scrollable row with a fixed wrench, independent second row, quick tools and the full named tools sheet. Implement simple line edits first, then larger transformations with preview and one undo per command. Add customization, Add keys, tool ordering and a searchable reference for supported shortcuts.

**Regression checks.** Exercise native Paste into an empty draft from another app, partial selection to Select all, cut and paste restrictions, Ctrl/Alt/Shift lock, Ctrl+Shift+arrows, Home/End, reversed selections, wrapped movement and focus in other fields. Check drag without key activation, lost permissions, indentation, block moves with bookmarks and undo. Upgrade populated and intentionally empty key layouts. Verify tool dismissal restores selection, scroll and keyboard across portrait and landscape.

**Performance targets.** Meet typing and key-scroll frame targets with two rows. Zero key-row rebuilds per character. Measure first and repeated tools opens separately, targeting under 100 ms to usable quick commands. Keep large sort, deduplication and other range transformations off the UI thread with one validated undoable publication.

### 8. Refine Find, results and safe replacement

**Work.** Retain the 100 ms debounce and dedicated search worker. Deliver compact Find, filters, frozen selection scope, multiline input and inline errors. Then add grouped, virtualized results, stacked and 60/40 landscape views, synchronized navigation and line actions. Request one extra occurrence to distinguish exactly 1,000 from 1,000+. Keep only 1,000 navigable.

Prepare exact scoped counts and bounded examples with the private replacement result. Confirm before publishing. Revalidate tab, document, revision, permissions, scope, query, replacement and options. Release canceled results. Tie the five-second accessible Undo action to the specific edit and tab.

**Regression checks.** Extend `SearchSafetyTest`, `EditorSearchInstrumentedTest` and Rust search tests. Cover 0, 1, 1,000 and 1,001 hits, multiple hits per line, invalid and zero-width regexes, captures, empty replacement, selection boundaries and stale confirmations. Check Back through expanded, split and compact views. Verify all eligible matches change in one undo step and a later edit can never be undone by an old message.

**Performance targets.** Target median 100 MB literal EOF result within 200 ms including debounce and within the relative budget. Compare native scan, preview preparation and confirmed publication separately, excluding user decision time. Avoid a second full scan on confirm. Meet frame targets while results arrive. Long regex calls may finish late but cannot publish stale work.

### 9. Finish the focused offline Markdown Reader

**Work.** Retain the sandboxed WebView, [renderer](../app/src/main/java/xyz/kalalokia/texto/markdown/MarkdownHtmlRenderer.kt), bundled Mermaid and 5 MiB limit. Use one Back action. Add Contents, rendered-text Find, synchronized Reader theme and typography preferences, code copy and wrap, diagram zoom and local errors. Include all rendering preferences and document identity in cache validation. Preserve reading position across reflow.

**Regression checks.** Extend `MarkdownHtmlRendererTest`, `MarkdownReaderInstrumentedTest` and `ReleaseReadinessTest`. Exercise unsaved, protected and heading-free Markdown, valid and invalid diagrams together offline, external links, copied code, exactly 5 MiB and one byte over. Switch tabs mid-render. Check Back first dismisses panels, then restores the correct editor mode, selection, viewport and keyboard.

**Performance targets.** No WebView startup on ordinary editor launch. Keep at most one active and one pending render. Compare cold and cached article openings separately against baseline. Target first Reader controls within 100 ms, independent of diagram completion. Check repeated open, close and theme cycles for retained pages and memory growth.

### 10. Complete Settings and the release review

**Work.** Bring feature preferences into the eight-category index, live samples, scoped resets, two-pane layout and local Settings search. Finish Advanced, offline Tips, Termux and ADB instructions with copy-only script preview, minimal About and searchable offline notices. Keep preview fixtures small. Reconcile the shipped UI, shortcut help, README, gallery and verification guidance.

**Regression checks.** Extend `SettingsStoreTest` and `EditorSettingsInstrumentedTest`. Test fresh installs and upgrades with explicit choices, reset isolation, search aliases and Back restoration, theme and overflow synchronization, fullscreen insets and independent Reader settings. Verify CLI examples and paths without executing scripts for the user. Repeat the complete [design sign-off matrix](ui-redesign.md#verification-before-implementation-sign-off) and [release checks](verification.md#regression-checklist), including API 26 and 35, ARM64 and x86_64, minified APKs, both native build orders, JNI exports and 16 KiB alignment.

**Performance targets.** Target p95 local Settings results within 100 ms of input. No full editor document, provider work or Reader initialization for the index. Repeat all phase 0 workloads, including interrupted recovery, with the final UI. Report baseline versus candidate latency, frame misses, memory and per-ABI APK size. Record untested devices explicitly before release sign-off.

## Change and rollback discipline

- **One behavior per review.** Start with the smallest failing regression case. Keep refactoring, storage migration and visual replacement separable. Run focused checks for each change and the relevant verification suites at each phase boundary. Exercise every changed interaction on a disposable emulator with the keyboard open and closed.
- **Update obsolete expectations explicitly.** Existing tests assert dual pills, a dropped second tab, hidden read-only mode controls, eight menu items, a disabled-by-default strip, immediate Replace All and Reader Edit. Replace those assertions alongside their owning phase. Retain the underlying safety checks. The existing swipe test calls next/previous directly, so add real drag coverage.
- **Preserve ownership.** Keep ordered file I/O, the process-wide draft writer and separate latest-request workers for search, syntax and Reader. Bound new work and caches. Capture snapshots under short locks. Validate before publication and close discarded wrappers even when callbacks are canceled. Change Kotlin declarations, JNI exports and packed layouts together.
- **Upgrade and rollback.** Read old preferences and drafts before writing new fields. Preserve explicit strip choices, use the new default for absent keys and migrate key layouts losslessly. Test rollback against synthetic upgraded data before relying on it. Revert a failing surface independently where compatible. If older readers could lose metadata or edits, retain the compatible reader and fix forward. Never clear user storage to recover from a migration.
- **Evidence per phase.** Record base and candidate revisions, test counts and failures, device and profile, before/after measurements, interaction captures, unresolved risks and the safe rollback point. Keep [deferred options](ui-redesign.md#deferred-options) outside this sequence.
