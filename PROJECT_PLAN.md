# Texto — Project Plan

> A fast, lightweight, phone-first plain text viewer and editor for Android, powered by a Rust core.

## 1. Vision

Texto opens any text file instantly — even very large ones — and lets you view or edit it with line numbers, search/replace (with regex), go to line, and light syntax coloring for common formats.

It is designed around **one-handed phone use**: a slim UI with maximum space for text, a terminal-style extra key row above the keyboard, a bottom find bar within thumb reach, and a tab switcher for multiple files. It is **not an IDE**. The goal is to be the quick, reliable editor you reach for to read a log, tweak a config, or jot a note.

### Principles

- **Speed first:** cold start, file open, and scrolling must feel instant.
- **Small:** minimal dependencies, target APK under ~5 MB (arm64 only, R8 shrinking).
- **Phone-first:** thumb-reachable controls, minimal chrome, no desktop-style clutter.
- **Safe:** never lose the user's work (draft recovery, clear save prompts).
- **Configurable:** the user decides what UI is shown.

---

## 2. Decisions (locked)

| # | Decision | Choice |
|---|----------|--------|
| 1 | Tab UI | **Tab switcher button with a count** and swipe between tabs. An optional tab strip is a setting. |
| 2 | Undo/Redo location | **Extra-key row + overflow menu** (keeps the top bar clean). |
| 3 | Autosave | **Drafts only.** Unsaved changes are kept in a hidden draft store for crash recovery. The real file is only written on explicit Save. |
| 4 | Save on a new file | **Always Save As** with a name/location prompt. |
| 5 | Core language | **Rust core via JNI** (buffer, undo, search, highlighting, file I/O). Kotlin only for UI and Android APIs. |

---

## 3. Feature List (v1)

### 3.1 File operations
- New, Open (system file picker / SAF), Save, Save As
- Open-with and share-to-app from other apps
- Recent files list on the empty/home state
- **Read-only files** open in view mode with **no edit toggle**, and show a small lock icon
- Encoding detection (UTF-8, UTF-16, Latin-1) and line-ending preservation (LF / CRLF / CR)

### 3.2 View / Edit mode
- One-tap toggle (pencil/eye icon in the top bar)
- View mode hides the keyboard and the extra-key row, giving more reading room
- Tapping text in view mode never opens the keyboard
- Setting: "Open files in view mode by default" (avoids accidental edits)

### 3.3 Editing
- Cut, copy, paste, select all
- Undo and redo (extra-key row, overflow menu, Ctrl+Z / Ctrl+Y), with grouped undo steps
- Selection handles and a long-press context menu
- Pinch-to-zoom font size

### 3.4 Tabs
- New tab, a tab switcher (button showing open-tab count → list with file name and modified dot), and swipe between tabs
- Optional horizontal tab strip (setting)
- **Close rules:**
  - Unmodified file → closes silently
  - Modified file → prompt: **Save / Discard / Cancel**
  - Untitled tab that is empty or only whitespace/blank lines → closes silently, no prompt
  - Untitled tab with real content → prompt: **Save As / Discard / Cancel**
- Draft recovery: unsaved changes in all tabs survive app kill, crash, or battery death, and are restored on the next launch

### 3.5 Maximum editing space
- Slim top bar (tab switcher, mode toggle, save, overflow)
- Optional fullscreen / auto-hide top bar while typing
- Find bar appears only when needed, at the bottom above the keyboard
- Status bar is one small line and can be hidden

### 3.6 Status bar (bottom, one line)

`Ln 42, Col 7` · `UTF-8` · `LF` · `Plain Text`

Each item is tappable:
- **Ln/Col** → opens Go to line
- **Encoding** → opens a re-open-with-encoding or convert dialog
- **LF/CRLF** → opens a line ending switch
- **Language** → opens the syntax picker

While text is selected, the position is replaced by the selection size (e.g. `12 chars selected`).

### 3.7 Search, Replace, Go to line
- **Find bar:** next/prev, match count (e.g. `3/17`), and toggles for **Case**, **Whole word**, **Regex**
- **Replace row:** expands from the find bar, with Replace and Replace All
- Regex capture groups in replace (`$1`), and an inline error for invalid patterns
- Highlights for visible matches
- **Go to line:** small dialog or bar taking `line` or `line:col`
- Search runs off the UI thread and is cancellable

### 3.8 Extra key row (above the keyboard)

Shown only in edit mode. Horizontally scrollable and customizable.

**Default order:**
`Tab` · `Ctrl` · `Alt` · `←` `↑` `↓` `→` · `Home` · `End` · `Del` · `PgUp` · `PgDn` · `Undo` · `Redo` · `Find`

- **Ctrl and Alt are sticky modifiers:** tap once to apply to the next key, double-tap to lock
- `Del` deletes forward (the character after the cursor)
- Optional symbol keys, off by default: `{ } [ ] ( ) " ' ; : = / \ | < > _ -`
- Users choose which buttons show and reorder them in settings

**Keyboard shortcuts (hardware keyboard):**

| Action | Shortcut |
|--------|----------|
| Find | Ctrl+F |
| Replace | Ctrl+H |
| Go to line | Ctrl+G |
| Next / previous match | F3 / Shift+F3 |
| Save | Ctrl+S |
| Undo / Redo | Ctrl+Z / Ctrl+Y |
| New tab | Ctrl+T |
| Close tab | Ctrl+W |

### 3.9 Syntax coloring (minor)
- Auto-detected by extension, with a manual override from the status bar
- Starter languages: JSON, Markdown, XML/HTML, YAML/INI, shell, Python, JavaScript, Kotlin/Java, C
- Only visible lines are tokenized, and results are cached
- Themes: Light, Dark, AMOLED black, Follow system

### 3.10 Settings (editor control)
- Show or hide line numbers
- Show or hide the status bar, and choose which items it shows
- Word wrap on/off
- Font size and font family
- Show whitespace characters (off by default)
- Highlight current line
- Tab width, tabs vs spaces
- Keep screen on while editing
- Default encoding and line ending for new files
- Theme
- Customize the extra key row
- Open files in view mode by default
- Tab strip on/off

### 3.11 Not in v1 (parked)
Find in all open tabs or folders, file browser/folder tree, code folding, autocomplete, split view, multiple cursors, cloud integration, plugins.

---

## 4. Wireframes

Reference wireframes are located in [`wireframes/`](file:///Volumes/Workspace/Projects/texto/wireframes/).

| Wireframe | Description | Reference |
|-----------|-------------|-----------|
| [01.png](file:///Volumes/Workspace/Projects/texto/wireframes/01.png) | Editor in edit mode — top bar, line numbers, text area, status bar, extra key row, keyboard |  |
| [02.png](file:///Volumes/Workspace/Projects/texto/wireframes/02.png) | View mode (no keyboard/key row) and read-only mode (lock icon, no edit toggle) |  |
| [03.png](file:///Volumes/Workspace/Projects/texto/wireframes/03.png) | Tab switcher and close-tab prompts (modified file, untitled with content, blank untitled) |  |
| [04.png](file:///Volumes/Workspace/Projects/texto/wireframes/04.png) | Find bar (collapsed), replace row (expanded), regex error inline, Go to line dialog |  |
| [05.png](file:///Volumes/Workspace/Projects/texto/wireframes/05.png) | Overflow menu, status bar pickers (encoding), settings, key row customizer |  |

HTML source files for the wireframes are also preserved alongside the PNGs for future editing.

---

## 5. Tech Stack & Architecture

### 5.1 Stack
- **Kotlin app shell:** screens, dialogs, settings, tab switcher, and SAF file access (DataStore for settings)
- **Custom `EditorView`:** a canvas-drawn view that renders only visible lines, with touch handling, selection handles, and `InputConnection`
- **Rust core:** a `cdylib` built with `cargo-ndk`, loaded as `libeditor_core.so`
- **Build:** Gradle runs `cargo ndk` before packaging. Release targets arm64-v8a only. Debug may add x86_64 for the emulator.
- **Min SDK:** 26+

### 5.2 Rust crates

| Crate | Used for |
|-------|----------|
| `ropey` | Text buffer (rope) with built-in line index and char/line/UTF-16 conversions |
| `regex` | Find and replace, with linear-time matching |
| `encoding_rs` | UTF-8, UTF-16, and Latin-1 decoding and encoding |
| `memmap2` | Fast loading of large files |
| `jni` | The Kotlin ↔ Rust bridge |

Highlighting uses hand-written line-based lexers — no tree-sitter in v1.

> [!NOTE]
> The Rust `regex` crate does not support lookahead, lookbehind, or backreferences (`\1`). This is acceptable for v1. If users need them later, `fancy-regex` can be added as a fallback engine.

### 5.3 Responsibility split

| Rust core | Kotlin |
|-----------|--------|
| `Document`: rope, undo/redo (grouped), line index | `EditorView`: drawing, touch, IME, selection handles |
| `Search`: plain and regex find, replace, replace all, cancellable | Find bar UI, match highlight drawing |
| `Highlighter`: lexers with per-line state, theme-agnostic token spans | Theme → color mapping |
| `FileIO`: decode, encode, detect line endings, mmap load | SAF open and save, URI permissions, read-only detection |
| Draft snapshot serialization | `DraftStore` scheduling (debounce), `TabManager`, settings |

### 5.4 JNI bridge rules

1. Kotlin holds an opaque `Long` handle to a Rust `Document`. All calls take the handle.
2. **Never pass the full text across JNI.** Pass offsets, line numbers, and ranges. Fetch only the visible lines per frame.
3. Highlight and search results return as packed `IntArray` (start, end, style), not objects.
4. **One offset unit at the boundary: UTF-16 code units.** Android's IME and `Editable` use them, and ropey can convert.
5. Every JNI entry point is wrapped in `catch_unwind`. Rust errors become Kotlin exceptions or error codes — never a crash.
6. Long operations (open, search, replace all) run on a Kotlin background thread. The cancel flag is an `AtomicBool` in Rust.
7. Use a lock (`RwLock`) per `Document` so reads for drawing never block on a background search.

### 5.5 Repository layout

```
texto/
  core-rs/                      ← standalone Rust crate (testable with cargo test, no Android needed)
    Cargo.toml
    src/
      lib.rs
      buffer.rs
      undo.rs
      search.rs
      io.rs
      jni_api.rs
      highlight/
        mod.rs
        json.rs
        markdown.rs
        ...
  app/                           ← Kotlin Android app
    ui/                          ← activities, screens, dialogs, settings, tab switcher
    editor/                      ← EditorView, gutter, selection, InputConnection, key row
    core/                        ← thin Kotlin wrappers over JNI
    data/                        ← settings, recent files
  wireframes/                    ← reference wireframes (PNGs + HTML source)
  PROJECT_PLAN.md
  AGENT_RULES.md
```

---

## 6. Performance Budgets

| Metric | Target |
|--------|--------|
| Cold start | under 300 ms to usable |
| Open 100 MB file | under 1 s to first screen |
| Scrolling | steady 60 fps (120 fps on capable devices) |
| Typing latency | no visible lag, even on large files |
| Release APK | under 5 MB |
| Memory | only visible lines and the buffer in memory — no full-text copies on every keystroke |

> [!NOTE]
> APK budget is 5 MB (not 3 MB) because the Rust `regex` and `encoding_rs` crates add ~1–2 MB. Use `opt-level = "s"`, `lto = true`, `codegen-units = 1`, `strip = true` in the release profile.

---

## 7. Development Phases

Each phase ends with a working, testable app and clear acceptance criteria. **One phase per agent session.** Commit to git after each phase.

### Phase 0: Toolchain ✅
- Install `rustup`, Android targets (`aarch64-linux-android`, `x86_64-linux-android`), NDK via SDK Manager, and `cargo-ndk`
- A Hello-World Rust function called from Kotlin through JNI, running on a real device
- Gradle task that builds the `.so` automatically

**Done when:** `./gradlew assembleDebug` builds the Rust library and the app prints a string from Rust.

### Phase 1: Rust core — buffer and files ✅
*(Pure `cargo test`, no Android needed)*
- `Document` on `ropey`: insert, delete, line and offset conversions, UTF-16 offsets
- Undo/redo with grouping
- Decode, encode, line-ending detection and preservation, mmap loading
- JNI wrappers and the Kotlin wrapper class
- SAF open and save in Kotlin

**Done when:** the crate's tests pass (including a 100 MB file test) and you can open and save a file on the device.

### Phase 2: Viewer ✅
- Custom `EditorView` fetches visible lines from Rust, with gutter, fling scroll, pinch zoom, optional word wrap
- Large file loading (memory-mapped or lazy)

**Done when:** a 100 MB file opens fast and scrolls smoothly.

### Phase 3: Editing ✅
- Cursor, selection, handles, context menu, `InputConnection` calling Rust insert/delete
- Undo/redo with grouping
- Extra key row with sticky Ctrl and Alt
- View/Edit mode toggle and the read-only rule

**Done when:** typing, selecting, copy/paste, and undo/redo work reliably with the Android keyboard.

### Phase 4: Tabs and file lifecycle ✅
- `TabManager`, the tab switcher, swipe between tabs
- Close rules and prompts (all cases from section 3.4)
- `DraftStore` with crash recovery
- Recent files and open-with intents

**Done when:** closing and recovery behave exactly as specified in section 3.4.

### Phase 5: Search and Replace (in Rust) ✅
- `Search` module: plain and regex, case and whole-word flags, replace with `$1`, cancellable
- Bottom find bar with toggles, match count, and highlights
- Replace and Replace All with capture groups
- Cancellable background search, inline regex errors
- Go to line, and the keyboard shortcuts

**Done when:** regex find/replace works on large files without blocking the UI.

### Phase 6: Status bar and syntax highlighting (in Rust) ✅
- Status bar with tappable items (all pickers from section 3.6)
- Lexers for the starter languages, with per-line state, visible lines only, cached
- Themes (Light, Dark, AMOLED, Follow system) in Kotlin, theme-agnostic token spans from Rust

**Done when:** colors appear only on visible lines, with no scroll lag.

### Phase 7: Settings and polish ✅
- All settings from section 3.10, including the key row customizer
- Fullscreen mode, keep screen on, and the optional tab strip
- R8 and shrinking, benchmarks against the budgets, and bug fixing

**Done when:** all budgets in section 6 are met.

### Phase 8: QA Defect Resolution & Verification ✅
- Resolved all 10 confirmed QA findings (BUG-01 through BUG-10):
  - BUG-06 (Critical): Wired responsive click listeners for "New tab" and "Open" in overflow menu
  - BUG-01 (High): Applied edge-to-edge window insets to SettingsActivity and KeyRowCustomizerActivity
  - BUG-08 (Medium): Implemented ExtraKeyRow sticky modifier double-tap LOCKED state machine
  - BUG-09 (Medium): Resolved triple-tap gesture line selection retention in EditorView
  - BUG-10 (Medium): Mode toggle button hidden for read-only documents per UI Spec Section 2 & 13
  - BUG-03 (Medium): Reconciled overflow menu to strictly contain the 8 prescribed items
  - BUG-07 (Medium): Displayed user-friendly directory path in tab switcher subtitle
  - BUG-02 (Low): Replaced revert icon with ic_arrow_back vector drawable in secondary activities
  - BUG-04 (Low): Bound hardware keyboard shortcut hints to physical keyboard presence
  - BUG-05 (Low): Formatted first-start onboarding tips to prevent right-margin truncation
- Automated tests: Added `BugFixesVerificationInstrumentedTest.kt` (all 85 connected instrumented tests pass)
- Release verdict: 100% verified on Android 15 emulator with zero regressions

### Phase 9: Domain/Namespace Migration & Settings Signature ✅
- Migrated application ID and namespace from `com.texto` to `xyz.kalalokia.texto`
- Refactored all source files across `main`, `test`, and `androidTest` into `xyz.kalalokia.texto`
- Synchronized JNI exports in `core-rs/src/jni_api.rs` to `Java_xyz_kalalokia_texto_core_NativeLib_*`
- Recompiled Rust native binaries for `arm64-v8a` and `x86_64` via `cargo-ndk`
- Updated Proguard/R8 rules and layout definitions
- Appended centered creator signature text `"Created by kalaLokia"` to the bottom of `activity_settings.xml`
- Verified: All 38 Rust unit tests pass, all Gradle unit tests pass, and connected instrumented tests pass on Android 15 emulator with visual screenshot verification

---

## 8. Working with the Agent

- **Save this document in the repo** and reference it in every session: "Read `PROJECT_PLAN.md` and implement Phase N only."
- Create `AGENT_RULES.md` with: pinned toolchain versions (NDK, Rust, `cargo-ndk`), JNI rules from section 5.4, Kotlin-only for UI, no heavy dependencies, never block the UI thread, never copy full text per keystroke, keep the interfaces in section 5.3, write unit tests for `core-rs/`.
- **One phase per session**, commit to git after each.
- **Build the Rust crate separately first** (Phases 0–1). Tell the agent: "Work only in `core-rs/`, run `cargo test`, don't touch Android yet." Fast feedback loop.
- Phase 0 is where agents most often get stuck. If the agent struggles with the Gradle + NDK wiring, do that step by hand from the `cargo-ndk` docs, then let the agent continue.
- Rust phases: run `cargo test` and `cargo clippy` before finishing. Kotlin phases: build and run unit tests.
- Test the JNI boundary with an instrumented test on a real device, not only the emulator.
- Add a simple **benchmark harness** early so regressions show up immediately.
- Test on a **real device**. IME behavior and scroll performance differ a lot from the emulator.

---

## 9. Risks and Mitigations

| Risk | Mitigation |
|------|------------|
| Toolchain setup (Rust, NDK, Gradle) fails or breaks on updates | Phase 0 isolated, pin versions in `AGENT_RULES.md` |
| JNI overhead or crashes | Rules in section 5.4, `catch_unwind`, packed arrays, no per-character calls |
| Offset mismatch (UTF-8 vs UTF-16) causing wrong cursor positions | One unit at the boundary (UTF-16), tests with emoji and CJK text |
| IME and composing text bugs in a custom view | Build incrementally, test on real keyboards (Gboard, Samsung). Fallback: Sora Editor for the view layer. |
| Selection handles and magnifier complexity | Start with basic handles, then refine. |
| Large file memory pressure | Memory-mapped loading and a rope buffer. Never hold duplicate copies. |
| Regex catastrophic backtracking | Not a risk with Rust `regex` (linear time), but keep cancel and timeout for huge files. |
| Rust `regex` lacks lookahead and backreferences | Acceptable for v1, show a clear error. Add `fancy-regex` as a fallback later if needed. |
| SAF quirks (permissions, read-only URIs) | Detect write access at open time, persist URI permissions. |
| Agent produces slow or bloated code | Enforce performance budgets in section 6, profile after each phase. |
| APK larger than expected | Budget is 5 MB, Rust release profile optimized for size. |

---

## 10. Development Principles & TDD

### 10.1 Test-Driven Development (TDD)

Every feature follows a **Red → Green → Refactor** cycle:

1. **Red:** Write a failing test that describes the expected behavior.
2. **Green:** Write the minimum code to make the test pass.
3. **Refactor:** Clean up the code while keeping all tests green.

**Rules:**
- No production code is written without a failing test first.
- Tests are committed alongside the code they test — never in a separate commit.
- Rust core (`core-rs/`): use `cargo test`. Aim for ≥90% coverage on `buffer`, `undo`, `search`, and `io` modules.
- Kotlin: use JUnit 5 for unit tests, Android instrumented tests for JNI boundary verification.
- Integration / UI tests: use the **emulator** (see §10.4). Never use a connected physical device for automated tests.

### 10.2 Core Development Principles

| Principle | Rule |
|-----------|------|
| **Single Responsibility** | Each module/class does one thing. `TextBuffer` doesn't know about UI. `EditorView` doesn't know about files. |
| **Interface-first** | Define interfaces/traits before implementation. Rust core exposes traits, Kotlin wraps them behind interfaces. This keeps Rust swappable. |
| **Fail fast** | Validate inputs at boundaries (JNI, SAF, user input). Return clear errors. Never silently corrupt data. |
| **No premature optimization** | Profile before optimizing. Use performance budgets (§6) as gates, not goals to over-engineer toward. |
| **Minimal dependencies** | Every dependency must justify its inclusion. Prefer standard library. No dependency without a reason documented in code comments. |
| **Immutable by default** | Use `val` over `var` in Kotlin, avoid `mut` where possible in Rust. Mutation is intentional and isolated. |
| **Defensive concurrency** | UI thread never does I/O or heavy computation. Background work is cancellable. Shared state uses `RwLock` (Rust) or coroutines with proper scoping (Kotlin). |

### 10.3 Code Quality Gates

Before any code is considered "done" for a phase:

- [ ] All existing tests pass (`cargo test`, `./gradlew test`)
- [ ] No warnings from `cargo clippy` or `./gradlew lint`
- [ ] Code is formatted (`cargo fmt`, ktlint or Android Studio formatter)
- [ ] New public APIs have doc comments (`///` in Rust, `/** */` in Kotlin)
- [ ] Performance budgets from §6 are not regressed (measure after each phase)
- [ ] No `TODO` or `FIXME` without a tracking note

### 10.4 Emulator & Device Policy

- **Emulator for development and testing.** Available AVDs: `Pixel_9_Pro`, `Pixel_9a`, `Pixel_9a_GAPI`. Use these for building, running, and integration testing.
- **Never use a connected physical device** for automated testing or deployment from the agent. If a user's phone is connected via ADB, ignore it completely.
- **UI integration tests** should run on the emulator once the app reaches a usable state (Phase 3+). Earlier phases focus on unit tests.
- Use `android screen` and `android layout` CLI commands for UI inspection on the emulator when needed.

### 10.5 Git & Version Control

- **Branching:** Create a feature branch for each phase (e.g., `phase-0/toolchain`, `phase-1/rust-core`).
- **Never commit without user permission.** Always ask the user before committing.
- **GPG signing is enabled.** After staging a commit, wait for the user to enter their GPG key passphrase before the commit completes.
- **Never merge feature branches** without user approval.
- **Commit messages:** Follow Conventional Commits format: `feat:`, `fix:`, `test:`, `docs:`, `refactor:`, `chore:`.
- **Atomic commits:** Each commit should be a single logical change that compiles and passes tests.

### 10.6 Development Cycle (per feature)

```
1. Write / update tests          (Red)
2. Implement the feature         (Green)
3. Refactor                      (Refactor)
4. Run full test suite           (cargo test + ./gradlew test)
5. Run lints and clippy          (cargo clippy + lint)
6. Format code                   (cargo fmt + ktlint)
7. Manual verification on emu    (when UI is involved)
8. Ask user to review & commit   (never auto-commit)
```

---

## 11. Toolchain Prerequisites

> [!IMPORTANT]
> The following tools **must be installed** before starting Phase 0. See [SETUP.md](file:///Volumes/Workspace/Projects/texto/SETUP.md) for installation instructions.

| Tool | Status | Notes |
|------|--------|-------|
| Android Studio | ✅ Installed | `/Applications/Android Studio.app` |
| Android SDK (platforms, build-tools) | ✅ Available | Platforms: 31–37, Build-tools: 35–37, via `~/Library/Android/sdk` |
| NDK 28.2 | ✅ Available | `~/Library/Android/sdk/ndk/28.2.13676358` |
| JDK (via Android Studio JBR) | ✅ Available | OpenJDK 25.0.4, at AS bundled JBR path |
| Emulator + AVDs | ✅ Configured | `Pixel_9_Pro`, `Pixel_9a`, `Pixel_9a_GAPI` |
| Rust (`rustup`, `cargo`) | ✅ Installed | v1.100.0 stable via rustup |
| `cargo-ndk` | ✅ Installed | v4.1.2 |
| Rust Android targets | ✅ Added | `aarch64-linux-android`, `x86_64-linux-android` |
| `android` CLI | ✅ Installed | v1.1.16919734, at `~/.local/bin/android` — for device interaction |
| Git | ✅ Installed | v2.54.0, GPG signing enabled |

---

## 12. Screens to Wireframe (reference)

1. Home / empty state: recent files, New, Open
2. Editor (edit mode): top bar, line numbers, text, status bar, extra key row, keyboard
3. Editor (view mode): same, but no keyboard or key row
4. Read-only file: view mode with a lock icon and no toggle
5. Tab switcher: list of tabs with modified dots, close buttons, and a new tab button
6. Find / Replace bar: collapsed (find only) and expanded (with replace), with toggles
7. Go to line: dialog or bar
8. Close-tab prompts: modified file, and untitled with content
9. Status bar tap actions: encoding, line ending, and language pickers
10. Overflow menu: Save As, Undo/Redo, Go to line, Settings, etc.
11. Settings: main list and the extra-key row customizer
