# Working on Texto

Texto is a lightweight, offline Android plain-text viewer and editor. A quick note and a 100 MB log should both feel natural on a phone. Start with [README.md](README.md) for features. See the [threading diagram](docs/architecture.md#threading-model) and [build prerequisites](docs/building.md#prerequisites). Use [the verification guide](docs/verification.md) for regression checks and performance comparisons. Check current source before relying on historical measurements.

## Product decisions

- Protect user text first. Only an explicit save may overwrite the source. Private recovery drafts are separate. Preserve encoding, line endings, dirty state, undo history and the ability to recover after failures.
- Keep the document visible and controls within thumb reach. Preserve one-handed operation, keyboard insets, extra keys, themes, wrap and settings. External opens start in View mode. Honor read-only restrictions on every mutation path.
- Aim for sub-second local 100 MB opens and smooth 60/120 Hz interaction. Keep the UI responsive while work is pending. Measure on suitable hardware before making frame-rate claims.
- Keep the APK and memory footprint small. Prefer existing dependencies and offline assets. Markdown and Mermaid must work without network access.

## Where to make changes

Kotlin paths below are relative to `app/src/main/java/xyz/kalalokia/texto/`. Rust paths are relative to `core-rs/src/`.

| Concern | Start here |
| --- | --- |
| Android lifecycle, intents, modes, bars and tab UI | `ui/MainActivity.kt`, `ui/TabsAdapter.kt`, `data/TabManager.kt`, `app/src/main/res/` |
| Typing, selection, gestures, drawing and wrapping | `editor/InputConnectionImpl.kt`, `editor/EditorView.kt`, `editor/SelectionManager.kt`, `editor/ViewportMath.kt` |
| Document ownership and calls across JNI | `core/DocumentWrapper.kt`, `core/NativeLib.kt` ↔ `jni_api.rs`, `handles.rs` |
| Text and undo | Rust owns the Ropey buffer in `document.rs`, with conversions in `buffer.rs` and history in `undo.rs` |
| File access, formats and recovery | `core/DocumentFiles.kt`, `core/FileTasks.kt`, `data/DraftStore.kt`, `io.rs` |
| Search, highlighting and reader | `core/LatestTask.kt`, `editor/SyntaxViewport.kt`, `markdown/MarkdownHtmlRenderer.kt`, `search.rs`, `highlight.rs`, `syntax.rs`, `markdown.rs` |

## Invariants to preserve

- Android text positions use UTF-16 code units. Convert explicitly at Rust boundaries. Test emoji, composing text and Gboard suggestions. Keep JNI declarations, exports and packed array layouts in sync.
- A native handle identifies one document lifetime. Reopening the same URI creates a new identity. Close owned wrappers, including discarded results. The registry removes closed IDs while in-flight calls retain their references.
- JNI runs on its caller's thread. Keep input and Canvas drawing on the UI thread. Fetch viewport-sized data and draw plain text while syntax spans are pending. Avoid full-document copies or scans per frame.
- File operations run in order. Search, syntax and Markdown use separate workers. Capture snapshots under short locks, do expensive work outside the lock and validate identity, revision and relevant options before publishing. Cancellation alone cannot prevent stale results.
- Replace All prepares a private result and applies it as one undoable edit only to the same writable revision. A save completion may clear dirty state or close a tab only if the tab, document, revision and format still match.
- The process-wide draft writer publishes content before metadata. Preserve the last good draft on failure. Avoid rewriting text for metadata-only changes. Restore the active tab first and retain saved tab order.

## Development workflow

1. Inspect `git status -sb` and the current diff. For implementation, reuse the active topic branch for related work across steps and phases. If starting on `main`, create one topic branch. A single agent should use focused commits for small changes. Subagents implementing independent features in parallel may use separate branches. Preserve unrelated work.
2. Run focused tests for the changed layer, then the relevant suites in the [verification guide](docs/verification.md). Before Android work, check the toolchain and disposable emulator. Use the emulator by default. Request a physical device only when the emulator cannot reliably answer a specific question. On an authorized phone, prefer Private Space and use Texto Device Test with disposable files. Run instrumentation only on disposable emulators because it clears private drafts. Never target personal data.
3. For UI changes, exercise the actual interaction on the emulator, including keyboard open and closed. For native or performance changes, check the packaged Rust profile. Keep generated binaries out of Git.
4. Report what changed, tests run and remaining risks. Commit only with explicit approval. Allow time for GPG pinentry, keep signing enabled and verify the resulting signature. Merge and push each require explicit instructions. Use `git merge --ff-only` on `main` after approval. If histories diverge, stop and review before integrating.

## Coordination

Before parallel edits, agree on file ownership and dependencies in the active discussion or PR. Assign one integrator for shared files, including [benchmark comparisons](docs/performance.md#current-comparisons). Send run conditions with results. The integrator checks comparability on the combined revision and reruns combined checks. Use the [PR handoff](.github/pull_request_template.md) in chat too.
