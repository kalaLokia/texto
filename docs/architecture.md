# Architecture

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

## Data Flow

### Opening a File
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

### Editing Text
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

## Threading Model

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

Find waits 100 ms after a query change. Replace All starts preparing a preview immediately. A dedicated worker searches a detached rope and checks for cancellation while scanning. Changing the query, options, active document or revision invalidates older results. Closing Find cancels pending work. Replace All builds a private rope, shares long unchanged ranges and, after confirmation, publishes one undoable edit only if the live document is still writable and at the captured revision. The same draft scheduling applies as for typing.

The scanner uses 128 KiB windows plus overlap based on the pattern's byte or newline bounds. An unbounded expression can require a contiguous scan. Texto reports an error if a window would exceed 128 MiB. Cancellation is cooperative and cannot interrupt a single regex engine call.

Saving captures a detached rope and its file format. Only a successful completion matching the original tab, document, revision and format can mark it clean or trigger a pending close. Later edits keep their recovery draft. Local files use a synced temporary file and a same-directory rename. Provider writes stage the encoded bytes before requesting truncation. A provider can still leave a partial destination if it fails during transfer. Texto keeps the draft and reports the failure. Non-seekable inputs use temporary storage and the same native decoder as regular files.

Each activity allows one running Markdown render and one pending request. Superseding a request discards its queued work. A running native call may finish, but only the current request can publish to the main thread's cache and WebView. Validation covers the tab, document instance, revision, theme, font size and reader lifetime.

See the [verification guide](verification.md) for file, search and rendering commands and [performance results](performance.md) and steps to test draft recovery.

## Draft recovery

After 500 ms of idle time, Texto captures a copy-on-write view of the edited tab. Switching tabs captures the outgoing tab immediately. Backgrounding queues the latest state without waiting for the timer. Repeated lifecycle callbacks skip unchanged states. Cursor movement, scrolling and tab reordering can update metadata without rewriting text.

A single background writer keeps at most one pending snapshot per tab. It writes exact UTF-8 text to a new private file, syncs it, then atomically replaces the tab's metadata file. That file identifies the published text and stores the source encoding, line ending setting, title, URI, order, cursor, scroll position and editing flags. Earlier drafts using paired `.meta` and `.txt` files remain readable.

**Recovery window** — An abrupt process exit can lose edits made since the last successful publication. This includes the idle delay, time waiting for other tabs and the write itself. A failed write leaves the previous published draft in place. Recovery files are separate from explicit saves.

## JNI Boundary Conventions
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
├── docs/verification.md        # Regression checks and benchmark procedures
└── README.md                   # Project documentation
```
