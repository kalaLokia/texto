# Texto

> A fast, lightweight, phone-first plain text viewer and editor for Android, powered by a high-performance Rust core.

---

## Overview

Texto is an ultra-responsive, distraction-free plain text editor designed specifically for one-handed mobile use. Built from the ground up for speed, reliability, and minimal resource usage, Texto uses a custom canvas-rendered editing surface in Kotlin backed by a native Rust engine (`ropey`) via JNI.

Whether reading a 100 MB log file, tweaking a configuration script, or taking quick notes on the go, Texto keeps editing responsive and restores the last successfully published draft after an interruption.

### Core Principles

- **Speed First:** Instant cold start, sub-second 100 MB file loading, and 60/120 fps smooth scrolling.
- **Lightweight & Efficient:** Minimal dependencies and lean native binaries optimized via LTO and R8.
- **Phone-First UX:** Slim top chrome, dual-pill tab switcher, docked bottom find/replace bar within thumb reach, and docked go-to-line bar.
- **Draft recovery** restores the last published draft after restart. Only an explicit save updates a source file.
- **Configurable:** Fully customizable extra key row, syntax themes, line numbers, word wrap, and formatting settings.

---

## Features

### ⚡ Text Engine & Performance
- **Rope Buffer:** Powered by Rust's `ropey` data structure for $O(\log n)$ text inserts, deletions, and line lookups.
- **Memory-Mapped I/O:** Fast, low-memory opening of large files via `memmap2`.
- **Zero Full-Text JNI Copying:** Only visible lines are transferred across the JNI boundary per frame.
- **Safe JNI Boundary:** All native entry points are wrapped with `catch_unwind`, operating purely on UTF-16 code unit offsets to seamlessly interface with Android's IME and `InputConnection`.

### 📱 Phone-First Interface
- **Dual View / Edit Modes:** Quick one-tap toggle between viewing (read-only posture with no virtual keyboard) and editing.
- **Intelligent Mode Defaulting:** Files opened from external sources (File Manager, Share sheet, or `texto` CLI) default to **View Mode** to prevent accidental keyboard popups, while files created or opened within the app default to **Edit Mode**.
- **Read-Only Protection:** Non-writable or protected files automatically open with a lock indicator and hide the edit toggle, preventing accidental modifications.
- **Compact Dual-Pill Header:** Shows the active file pill and adjacent tab pill, with an interactive tab count chip and middle ellipsis for long file names.
- **Dropdown Tab Switcher:** Slide-down panel from the header with tab count, drag-and-drop reordering, individual close buttons, stationary file titles with middle ellipsis, and full absolute POSIX paths (`/storage/emulated/0/...`) with smooth marquee scrolling for long paths.
- **Right-Aligned Status Bar:** Tappable items for cursor position (`Ln`, `Col`) / selection character count, file encoding, line endings, and syntax highlighter.

### ⌨️ Terminal-Style Extra Key Row
- Scrollable accessory bar docked directly above the virtual keyboard in edit mode.
- Sticky `Ctrl` and `Alt` modifier keys with single-tap toggle and double-tap persistent lock.
- Navigation and editing keys: Arrow keys (`←`, `↑`, `↓`, `→`), `Home`, `End`, `Del` (forward delete), `PgUp`, `PgDn`, `Undo`, `Redo`, and `Find`.
- **Customizable:** Show, hide, and drag-and-drop reorder buttons (including optional programming symbols) via the Key Row Customizer in Settings.

### 🔍 Find, Replace & Go To Line
- **Bottom Find Bar:** Non-intrusive bottom search bar docked above the keyboard.
- **Regex & Plain Search:** Regex search and replace with capture group replacement (`$1`), case sensitivity, and whole-word toggles.
- **Snapshot search** scans a consistent copy-on-write view of the text. The Find bar shows up to 1,000 matches. Replace All processes every match and can be undone in one step.
- **Docked Go to Line:** Jump to `line` or `line:col` with instantaneous bounds validation.

### 🎨 Syntax Highlighting & Themes
- Built-in lightweight, line-based lexers for common formats:
  - JSON, Markdown, XML/HTML, YAML/INI, Shell scripts, Python, JavaScript, Kotlin/Java, C/C++
- The editor draws text immediately. A background worker fills in colors for visible lines and nearby rows.
- Themes: **Light**, **Dark**, **AMOLED Black**, and **Follow System**.

### 📖 Mobile Markdown Reader (with Offline Mermaid)
- **Full-Screen Reader:** Read `.md` and `.markdown` documents in an elegant, mobile-optimized typography layout.
- **Intuitive Entry Points:**
  - **Long-press on Eye Toggle:** Long press the View segment while viewing an eligible Markdown file (with haptic tick) to open the Reader.
  - **Overflow Menu:** Tap `"Read as Markdown"` at the top of the overflow menu's action group (works across Edit, View, and Read-Only files).
  - **Live Buffer Support:** Opening from Edit mode renders live unsaved edits immediately while hiding the virtual keyboard.
- **Dedicated Container Scrolling:**
  - Tables (`.tbl`), fenced code blocks (`.code`), and Mermaid diagrams (`.mermaid`) scroll horizontally in dedicated containers with `-webkit-overflow-scrolling: touch` and subtle edge fades, ensuring the main document never scrolls sideways.
- **Dedicated Dark / Light Reader Theme Toggle:**
  - Instant theme switcher in the Reader top bar (Sun / Moon icon) to toggle between Dark and Light reading modes on the fly.
  - Reader-specific: changes only the Markdown reading surface and Reader bar without modifying the underlying editor theme or app settings.
- **Offline Mermaid Integration:**
  - Bundled offline `mermaid.min.js` renders diagrams at natural size without any network access.
  - Resilient error handling: syntax errors in diagrams render a clean `"Diagram error: <message>"` notice with the source, keeping the rest of the page intact.
- **Seamless State & Scroll Restoration:**
  - Exiting the Reader (via Close button, Android Back button, or system back gesture) restores the exact tab, mode, scroll position, cursor offset, and selection bounds.
  - In-memory per-tab scroll memory resumes reading position if document revision is unchanged.
  - Fast-path Edit button switches directly to editing mode.
- **Sandboxed Security & Zero White Flash:**
  - Sandboxed WebView with file/content access disabled, network loads blocked, and external links routed via system browser.
  - Background color is injected from the active editor theme before loading, preventing white flashes in Dark and AMOLED Black modes.

### 📄 Encoding & Line Endings
- Encoding detection and conversion for **UTF-8**, **UTF-16 LE**, **UTF-16 BE**, and **Latin-1 (Windows-1252)**.
- Reopen files with a selected encoding or convert in-place.
- Line ending preservation and conversion: **LF** (Unix/macOS), **CRLF** (Windows), and **CR** (Classic Mac).

---

## Architecture

Texto employs a layered architecture cleanly separating Android UI and platform integration from core text and file data structures.

```mermaid
flowchart TD
    subgraph Android["Android App (Kotlin)"]
        UI["UI Layer\n(MainActivity, SettingsActivity, KeyRowCustomizer)"]
        EV["EditorView\n(Custom Canvas View)"]
        TM["TabManager"]
        DS["DraftStore"]
        SAF["SAF File Access"]
        JNI["JNI Bridge\n(NativeLib & DocumentWrapper)"]
    end

    subgraph Rust["Rust Core (libeditor_core.so)"]
        DOC["Document\n(ropey rope buffer)"]
        UNDO["UndoManager\n(grouped edit stack)"]
        SEARCH["SearchEngine\n(regex engine)"]
        HL["Highlighter\n(line-based lexers)"]
        FIO["FileIO\n(encoding_rs + memmap2)"]
        JAPI["jni_api.rs\n(#[unsafe(no_mangle)] exports)"]
    end

    UI --> EV
    UI --> TM
    UI --> SAF
    TM --> DS
    EV --> JNI
    SAF --> JNI
    JNI --> JAPI
    JAPI --> DOC
    JAPI --> SEARCH
    JAPI --> HL
    JAPI --> FIO
    DOC --> UNDO
```

### Data Flow

#### Opening a File
```mermaid
sequenceDiagram
    participant U as User
    participant UI as Kotlin UI
    participant SAF as SAF
    participant IO as File worker
    participant JNI as JNI Bridge
    participant RS as Rust Core

    U->>UI: Tap Open
    UI->>SAF: Launch file picker
    SAF-->>UI: URI + permissions
    UI->>IO: Queue URI and grant flags
    IO->>JNI: Open path, descriptor or staged stream
    JNI->>RS: file_open(fd)
    RS->>RS: mmap + detect encoding
    RS->>RS: Create Document (rope)
    RS-->>JNI: document_handle (Long)
    JNI-->>IO: DocumentWrapper
    IO-->>UI: Publish tab if still valid
    UI->>JNI: getVisibleLines(handle, start, end)
    JNI->>RS: get_lines(handle, range)
    RS-->>JNI: line data (UTF-16)
    JNI-->>UI: String[]
    UI->>UI: EditorView.draw()
```

#### Editing Text
```mermaid
sequenceDiagram
    participant IME as Android IME
    participant EV as EditorView
    participant JNI as JNI Bridge
    participant RS as Rust Core

    IME->>EV: commitText("hello")
    EV->>JNI: insert(handle, offset_utf16, "hello")
    JNI->>RS: doc_insert(handle, offset, text)
    RS->>RS: rope.insert() + push undo
    RS-->>JNI: new cursor offset
    JNI-->>EV: updated offset
    EV->>JNI: getVisibleLines(handle, range)
    RS-->>JNI: updated lines
    EV->>EV: invalidate() -> redraw
```

### Threading Model

```mermaid
flowchart LR
    subgraph Main["Main / UI Thread"]
        edit["Input and live edits"]
        draw["Canvas drawing and visible colors"]
        find["Find bar and navigation"]
        files["File requests and tab state"]
        capture["Capture tab state"]
        reader["Reader UI and cache"]
    end
    subgraph Files["Ordered file worker"]
        io["Open, save and restore"]
    end
    subgraph Drafts["Process-wide draft writer"]
        persist["Sync content and publish metadata"]
    end
    subgraph Syntax["Single highlighting worker"]
        lex["Lexer checkpoints and nearby spans"]
    end
    subgraph Search["Single search worker"]
        scan["Find and prepare Replace All"]
    end
    subgraph Worker["Single reader worker"]
        render["Markdown and themed HTML"]
    end
    subgraph Rust["Rust native core"]
        doc["Document behind RwLock"]
        snapshot["Shared rope snapshot"]
    end
    edit -->|write| doc
    draw -->|read visible text| doc
    draw -->|viewport request| lex
    lex -->|use| snapshot
    lex -->|current colors| draw
    doc -->|short read lock| snapshot
    find -->|request| scan
    scan -->|use| snapshot
    scan -->|validated result| find
    files -->|enqueue| io
    io -->|validated completion| files
    io -->|save detached snapshot| snapshot
    capture -->|detached snapshot| persist
    persist -->|use| snapshot
    reader -->|request| render
    render -->|use| snapshot
    render -->|validated result| reader
```

JNI runs on its caller's thread. A bounded FIFO file worker handles URI resolution, provider access, opening, encoding changes that reopen files, explicit saves and draft loading. On startup the active draft loads first. Other drafts join the tab list in their saved order. The UI can accept input while recovery runs. Single-match edits run on the UI thread.

Canvas draws from one cached page keyed by document, revision and language. The page includes up to 128 extra lines on each side. Missing colors fall back to plain text while the editor continues drawing selection, search results, gutter and cursor. The highlighting worker can discard superseded requests. Rust captures the rope and lexer checkpoints during a short read lock, scans outside the document lock and publishes checkpoints only for a matching revision and language.

Stateful lexers store a checkpoint every 128 lines. A local edit invalidates the affected region. When the new lexer state matches the old state beyond the edit, the remaining unchanged checkpoints are reusable. Line structure changes invalidate the suffix. Undo, redo, Replace All and language changes reset the index. Wrapped layout updates reuse unaffected line counts after a single insertion or deletion. Width changes and multiple revisions require a full layout. Full layouts count ASCII lines directly in rope chunks when LF or CRLF separates lines. Other inputs use the general Unicode path.

Find waits 100 ms after a query change. Replace All starts immediately. A dedicated worker searches a detached rope and checks for cancellation while scanning. Changing the query, options, active document or revision invalidates older results. Closing Find cancels pending work. Replace All builds a private rope, shares long unchanged ranges and publishes one undoable edit only if the live document is still writable and at the captured revision. The same draft scheduling applies as for typing.

The scanner uses 128 KiB windows plus overlap based on the pattern's byte or newline bounds. An unbounded expression can require a contiguous scan. Texto reports an error if a window would exceed 128 MiB. Cancellation is cooperative and cannot interrupt a single regex engine call.

Saving captures a detached rope and its file format. Only a successful completion matching the original tab, document, revision and format can mark it clean or trigger a pending close. Later edits keep their recovery draft. Local files use a synced temporary file and a same-directory rename. Provider writes stage the encoded bytes before requesting truncation. A provider can still leave a partial destination if it fails during transfer. Texto keeps the draft and reports the failure. Non-seekable inputs use temporary storage and the same native decoder as regular files.

Each activity allows one running Markdown render and one pending request. Superseding a request discards its queued work. A running native call may finish, but only the current request can publish to the main thread's cache and WebView. Validation covers the tab, document instance, revision, theme, font size and reader lifetime.

See the [verification guide](docs/verification.md) for file, search and rendering benchmarks and steps to test draft recovery.

### Draft recovery

After 500 ms of idle time, Texto captures a copy-on-write view of the edited tab. Switching tabs captures the outgoing tab immediately. Backgrounding queues the latest state without waiting for the timer. Repeated lifecycle callbacks skip unchanged states. Cursor movement, scrolling and tab reordering can update metadata without rewriting text.

A single background writer keeps at most one pending snapshot per tab. It writes exact UTF-8 text to a new private file, syncs it, then atomically replaces the tab's metadata file. That file identifies the published text and stores the source encoding, line ending setting, title, URI, order, cursor, scroll position and editing flags. Earlier drafts using paired `.meta` and `.txt` files remain readable.

**Recovery window** — An abrupt process exit can lose edits made since the last successful publication. This includes the idle delay, time waiting for other tabs and the write itself. A failed write leaves the previous published draft in place. Recovery files are separate from explicit saves.

### JNI Boundary Conventions
1. **Document ownership** uses process-local `Long` IDs that are never reused. Each JNI operation acquires a reference-counted entry before releasing the registry lock. Closing removes the ID immediately. In-flight calls keep their reference until they finish, and subsequent calls fail safely.
2. **UTF-16 Code Units:** All string offsets crossing the JNI boundary are indexed in UTF-16 code units, matching Android IME and `Spannable` semantics.
3. **Viewport Batching:** Only visible viewport lines are requested for rendering, keeping per-frame JNI overhead minimal.
4. **Packed Return Arrays:** Search matches and token spans are returned as flat primitive `IntArray` buffers (`[start, end, type, ...]`) rather than heavy object allocations.
5. **Panic Safety:** Every JNI export function wraps execution in `std::panic::catch_unwind` to translate panics into JVM exceptions rather than process aborts.

---

## Project Structure

```
texto/
├── app/                        # Android application module (Kotlin)
│   ├── src/
│   │   ├── main/
│   │   │   ├── assets/markdown/ # md.html, md.css, and offline mermaid.min.js
│   │   │   ├── java/xyz/kalalokia/texto/
│   │   │   │   ├── core/       # NativeLib, DocumentWrapper, DocumentFiles and FileTasks
│   │   │   │   ├── data/       # TabManager, DraftStore, SettingsStore, RecentFilesStore
│   │   │   │   ├── editor/     # EditorView, GutterRenderer, InputConnectionImpl, ExtraKeyRow
│   │   │   │   ├── markdown/   # MarkdownHtmlRenderer and theme injection
│   │   │   │   ├── theme/      # EditorTheme semantic color definitions
│   │   │   │   └── ui/         # MainActivity, SettingsActivity, KeyRowCustomizerActivity
│   │   │   └── res/            # Layouts, vector drawables, themes, and colors
│   │   ├── test/               # Local JVM unit tests
│   │   └── androidTest/        # Connected Android instrumented tests
│   └── build.gradle.kts
│
├── core-rs/                    # Rust core library (libeditor_core.so)
│   ├── Cargo.toml
│   └── src/
│       ├── lib.rs              # Crate root
│       ├── handles.rs          # Native document registry and save coordination
│       ├── document.rs         # Document struct, ropey integration, metadata
│       ├── buffer.rs           # Buffer operations, line & offset conversions
│       ├── markdown.rs         # pulldown-cmark pipeline with custom event mapping
│       ├── undo.rs             # Undo/Redo stack with time-proximity grouping
│       ├── search.rs           # Regex and plain search engine
│       ├── highlight.rs        # Snapshot scanning and lexer checkpoints
│       ├── syntax.rs           # Hand-written line-based lexers
│       ├── io.rs               # Encoding detection, memmap loading, and saving
│       └── jni_api.rs          # Exported JNI endpoints
│
├── gradle/                     # Gradle wrapper and version catalog
├── build.gradle.kts            # Root build script
├── settings.gradle.kts         # Settings script
├── AGENTS.md                   # Project context and contributor workflow
├── docs/verification.md        # Regression checks and benchmark reference
└── README.md                   # Project documentation
```

---

## Getting Started

### Prerequisites

- **Android Studio** or Android SDK command-line tools:
  - Android SDK Platform 35 (minimum runtime API 26)
  - Android NDK: version 28+ (e.g., `28.2.13676358`)
  - JDK 17 or higher
- **Rust Toolchain:**
  - `rustup` with stable toolchain (1.100+)
  - `cargo-ndk` (`cargo install cargo-ndk`)
  - Android target architectures:
    ```bash
    rustup target add aarch64-linux-android
    rustup target add x86_64-linux-android
    ```

### Building the Rust Native Core

From the repository root, run the host tests and generate both native profiles.

```bash
cargo test --locked --manifest-path core-rs/Cargo.toml
./gradlew cargoNdkBuild
```

### Building and Running the Android App

From the repository root:

```bash
# Build APKs for ARM64, x86_64 and both ABIs together
./gradlew assembleDebug assembleRelease

# Benchmark an optimized Rust library with Android instrumentation
./gradlew -PoptimizedRust=true assembleDebug assembleDebugAndroidTest

# Run unit tests
./gradlew test

# Run only with a disposable emulator as the sole connected device. Tests clear private drafts.
./gradlew connectedDebugAndroidTest
```

Gradle builds the matching native libraries automatically in separate debug and release directories under `app/build/generated/rust`. Files generated by older builds under `app/src/main/jniLibs` are ignored. The benchmark property applies only to the requested build. Run `./gradlew assembleDebug` without it to restore the development profile. See the [verification guide](docs/verification.md) for coverage and remaining limits.

---

## Terminal Integration (`texto` CLI)

Texto can be launched directly from **Termux** or any Android terminal, mirroring the familiar `code <file>` workflow of VS Code.

### Commands

| Command | Action |
|---------|--------|
| `texto <file>` | Opens the specified file (or creates it if it doesn't exist yet) |
| `texto .` | Opens all text files in the current working directory as tabs |
| `texto` | Brings Texto to the foreground |
| `texto file1 file2` | Opens multiple files across tabs |

### 1-Step Setup (Termux, ADB & Local Terminal)

In Texto, navigate to **Settings** → **Terminal CLI (Termux & ADB)** and tap **Copy Script**, then paste into your terminal:

```bash
INSTALL_PATH="${PREFIX:-/data/local/tmp}/bin/texto"
[ ! -d "${PREFIX:-/data/local/tmp}/bin" ] && INSTALL_PATH="${PREFIX:-/data/local/tmp}/texto"

cat << 'EOF' > "$INSTALL_PATH"
#!/bin/sh
if [ $# -eq 0 ]; then
  am start -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  exit 0
fi
for arg in "$@"; do
  if [ "$arg" = "." ]; then
    am start -a android.intent.action.VIEW -d "file://$(pwd)" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
    continue
  fi
  TARGET=$(realpath "$arg" 2>/dev/null || echo "$(pwd)/$arg")
  if [ -d "$TARGET" ]; then
    am start -a android.intent.action.VIEW -d "file://$TARGET" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  else
    [ ! -e "$TARGET" ] && touch "$TARGET" 2>/dev/null
    which termux-open >/dev/null 2>&1 && termux-open --send "$TARGET" 2>/dev/null || \
    am start -a android.intent.action.VIEW -d "file://$TARGET" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  fi
done
EOF
chmod +x "$INSTALL_PATH"
[ -z "$PREFIX" ] && alias texto="$INSTALL_PATH"
```

---

## Keyboard Shortcuts (Hardware Keyboard)

| Action | Shortcut |
|--------|----------|
| **Find** | `Ctrl + F` |
| **Replace** | `Ctrl + H` |
| **Go to Line** | `Ctrl + G` |
| **Select Line** | `Ctrl + L` |
| **Save** | `Ctrl + S` |
| **New Tab** | `Ctrl + T` |
| **Close Tab** | `Ctrl + W` |
| **Next / Previous Tab** | `Ctrl + Tab` / `Ctrl + Shift + Tab` |
| **Next / Previous Match** | `F3` / `Shift + F3` |
| **Undo / Redo** | `Ctrl + Z` / `Ctrl + Y` |

---

## License & Credits

Created by **kalaLokia**.
