# Working on Texto

Texto is a lightweight, offline Android plain-text viewer and editor. A quick note and a 100 MB log should both feel natural on a phone. Start with [README.md](README.md) for features. See the [threading diagram](docs/architecture.md#threading-model) and [build prerequisites](docs/building.md#prerequisites). Use [the verification guide](docs/verification.md) for regression checks and performance comparisons. Check current source before relying on historical measurements.

## Product decisions

- Protect user text first. Only an explicit save may overwrite the source. Private recovery drafts are separate. Preserve encoding, line endings, dirty state, undo history and the ability to recover after failures.
- Keep the document visible and controls within thumb reach. Preserve one-handed operation, keyboard insets, extra keys, themes, wrap and settings. External opens start in View mode. Honor read-only restrictions on every mutation path.
- Aim for sub-second local 100 MB opens and smooth 60/120 Hz interaction. Keep the UI responsive while work is pending. Measure on suitable hardware before making frame-rate claims.
- Keep the APK and memory footprint small. Prefer existing dependencies and offline assets. Markdown and Mermaid must work without network access.

## Where to make changes

Kotlin paths are relative to `app/src/main/java/xyz/kalalokia/texto/`, Rust paths to `core-rs/src/` and other paths to the repository root.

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
- JNI runs on its caller's thread. Keep blocking work off the UI thread. Keep input and Canvas drawing on the UI thread. Fetch viewport-sized data and draw plain text while syntax spans are pending. Avoid full-document copies or scans per frame.
- File operations run in order. Search, syntax and Markdown use separate workers. Capture snapshots under short locks, do expensive work outside the lock and validate identity, revision and relevant options before publishing. Cancellation alone cannot prevent stale results.
- Replace All prepares a private result and applies it as one undoable edit only to the same writable revision. A save completion may clear dirty state or close a tab only if the tab, document, revision and format still match.
- The process-wide draft writer publishes content before metadata. Preserve the last good draft on failure. Avoid rewriting text for metadata-only changes. Restore the active tab first and retain saved tab order.

## Scope and judgment

- Stay within the request. Report unrelated findings separately. Reuse existing solutions and avoid unnecessary complexity.
- Reconcile plans with the current source, working tree and completed work. Preserve agreed intent and flag material conflicts.
- Verify external and subagent findings against the current source before acting on them.

## Development workflow

1. Inspect `git status -sb` and the current diff. Reuse the active topic branch for related work. For unrelated work or when starting on `main`, use a separate topic branch. Preserve existing work and group changes for focused commits.
2. Add or update focused tests for changed behavior, relevant edge cases and failure paths. For bug fixes, include a regression test where practical. Run focused tests first, then the relevant suites in the [verification guide](docs/verification.md).
3. Before Android work, check the toolchain and disposable emulator. Run instrumentation only on an explicitly targeted, verified disposable emulator because it clears private drafts. Request a physical device only when the emulator cannot reliably answer a specific question. On an authorized phone, prefer Private Space and use Texto Device Test with disposable files. Never target personal data.
4. For UI changes, exercise the actual interaction on the emulator with the keyboard open and closed. For native or performance changes, check the packaged Rust profile. Keep generated binaries out of Git.
5. Verify completion against the request and subsequent decisions. Report changes, tests run, meaningful coverage gaps and remaining risks.
6. Commit, merge and push each require explicit approval. Keep signing enabled, allow time for GPG pinentry and verify with `git verify-commit HEAD`. Use `git merge --ff-only` on `main`. If histories diverge, stop and review before integrating.

## Coordination

Before parallel edits, agree on file ownership and dependencies in the active discussion or PR. Use separate worktrees when parallel implementation requires independent branches. Assign one integrator for shared files, including [benchmark comparisons](docs/performance.md#current-comparisons). Send run conditions with results. The integrator checks comparability on the combined revision and reruns combined checks. Use the [PR handoff](.github/pull_request_template.md) in chat too.
