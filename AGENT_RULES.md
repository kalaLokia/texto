# Texto — Agent Rules

> Rules and constraints for any AI agent working on this project. Read this file at the start of every session.

## Golden Rules

1. **Read `PROJECT_PLAN.md` first.** Understand the full plan before touching code.
2. **One phase per session.** Do not jump ahead or mix phases.
3. **TDD always.** Write failing tests first, then code, then refactor. No exceptions.
4. **Never commit without user permission.** Stage changes and ask. GPG signing is active — wait for the user to enter the passphrase.
5. **Never merge branches** without user approval.
6. **Never use a connected physical device.** Use emulators only (`Pixel_9_Pro`, `Pixel_9a`, `Pixel_9a_GAPI`).

## Architecture Constraints

### Rust Core (`core-rs/`)
- All text manipulation, search, undo/redo, file encoding, and highlighting live in Rust.
- Testable with `cargo test` alone — no Android dependency for core logic.
- Run `cargo test` and `cargo clippy` before finishing any Rust work.
- Run `cargo fmt` to format all Rust code.
- Use `#[cfg(test)]` modules in each source file for unit tests.
- Target ≥90% test coverage on `buffer`, `undo`, `search`, `io` modules.

### Kotlin App (`app/`)
- Kotlin is **only** for UI, Android APIs (SAF, DataStore, IME), and thin JNI wrappers.
- No heavy third-party dependencies without explicit justification.
- Never block the UI thread. Use Kotlin coroutines for background work.
- Run `./gradlew test` and `./gradlew lint` before finishing Kotlin work.

### JNI Bridge — Mandatory Rules
1. Kotlin holds an opaque `Long` handle to a Rust `Document`. All calls take the handle.
2. **Never pass the full text across JNI.** Pass offsets, line numbers, and ranges. Fetch only visible lines per frame.
3. Highlight and search results return as packed `IntArray` (start, end, style) — not objects.
4. **One offset unit at the boundary: UTF-16 code units.** Android's IME uses them; `ropey` can convert.
5. Every JNI entry point is wrapped in `catch_unwind`. Rust errors become Kotlin exceptions — never a crash.
6. Long operations (open, search, replace all) run on a Kotlin background thread. The cancel flag is an `AtomicBool` in Rust.
7. Use `RwLock` per `Document` so reads for drawing never block on a background search.
8. No per-character JNI calls. Batch operations (e.g., insert a string, not insert char-by-char).

## Pinned Versions

| Tool | Version | Notes |
|------|---------|-------|
| NDK | 28.2.13676358 | Installed at `~/Library/Android/sdk/ndk/28.2.13676358` |
| Rust | 1.100.0 (stable) | Via `rustup`. **Uses `#[unsafe(no_mangle)]` syntax** (not `#[no_mangle]`). |
| `cargo-ndk` | latest | `cargo install cargo-ndk` |
| Min SDK | 26 | Android 8.0+ |
| Target SDK | 35+ | Latest stable |
| Kotlin | As bundled with AGP | |
| `ropey` | latest | Text buffer |
| `regex` | latest | Search — linear time only |
| `encoding_rs` | latest | Encoding detection |
| `memmap2` | latest | Large file loading |
| `jni` | latest | Rust ↔ JVM bridge |

## Rust Release Profile

```toml
[profile.release]
opt-level = "s"
lto = true
codegen-units = 1
strip = true
panic = "abort"
```

## Code Style

- **Rust:** Follow `rustfmt` defaults. Use `clippy` with no warnings allowed.
- **Kotlin:** Follow Android Kotlin style guide. Use `ktlint` or the IDE formatter.
- **Naming:** Descriptive names. No abbreviations except widely known ones (e.g., `col`, `ln`, `idx`).
- **Comments:** Explain *why*, not *what*. All public APIs get doc comments.
- **Error handling:** No `unwrap()` in production Rust code (use `expect()` with messages, or proper error handling). No swallowed exceptions in Kotlin.

## Performance Rules

- Never copy the full document text. Use ranges and views.
- Only tokenize visible lines for syntax highlighting.
- Memory-map large files. Never load a 100 MB file fully into heap.
- Render only visible lines in `EditorView`. No off-screen drawing.
- Debounce draft saves (e.g., 2 seconds after last edit).
- Profile after every phase. Regressions in §6 budgets are bugs.

## Testing Strategy

| Layer | Framework | What to test |
|-------|-----------|--------------|
| Rust core | `cargo test` | Buffer ops, undo/redo, search, encoding, line endings, edge cases (empty, huge, emoji, CJK) |
| JNI boundary | Android instrumented tests | Handle lifecycle, offset conversions, error propagation, thread safety |
| Kotlin units | JUnit 5 | TabManager, DraftStore, settings logic, close rules |
| UI / Integration | Emulator + `android` CLI | App launch, file open/save, editing flow, search flow — from Phase 3+ |

## Emulator Usage

- **Always use emulator** for running and testing the app.
- Available AVDs: `Pixel_9_Pro`, `Pixel_9a`, `Pixel_9a_GAPI`
- Start emulator: `$ANDROID_HOME/emulator/emulator -avd Pixel_9a &` (or via Android Device Hub)
- **If a physical device is connected, ignore it.** Never deploy to or test on a user's phone.
- UI integration tests begin at Phase 3 when the app has a usable editing surface.

## Git Workflow

- **Branch per phase:** `phase-0/toolchain`, `phase-1/rust-core`, etc.
- **Conventional Commits:** `feat:`, `fix:`, `test:`, `docs:`, `refactor:`, `chore:`
- **Always ask before committing.** The user has GPG signing — wait for passphrase entry.
- **Always ask before merging** a phase branch into `main`.
- **Never force push** or rewrite history on `main`.

## What NOT to Do

- ❌ Add tree-sitter, LSP, or heavyweight parsing in v1
- ❌ Use Jetpack Compose for the editor view (it's a custom Canvas view)
- ❌ Add network/cloud features
- ❌ Add plugin systems
- ❌ Optimize before profiling
- ❌ Deploy to a physical device
- ❌ Commit without asking
- ❌ Skip tests
