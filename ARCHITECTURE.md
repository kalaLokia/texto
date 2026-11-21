# Texto — Architecture

> Technical architecture reference for the Texto text editor.

## High-Level Architecture

```mermaid
flowchart TD
    subgraph Android["Android App (Kotlin)"]
        UI["UI Layer\n(Activities, Dialogs, Settings)"]
        EV["EditorView\n(Custom Canvas View)"]
        TM["TabManager"]
        DS["DraftStore"]
        SAF["SAF File Access"]
        JNI["JNI Bridge\n(Kotlin wrappers)"]
    end

    subgraph Rust["Rust Core (libeditor_core.so)"]
        DOC["Document\n(ropey rope buffer)"]
        UNDO["UndoManager\n(grouped operations)"]
        SEARCH["SearchEngine\n(regex crate)"]
        HL["Highlighter\n(line-based lexers)"]
        FIO["FileIO\n(encoding_rs + memmap2)"]
        JAPI["jni_api.rs\n(JNI exports)"]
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

### Opening a file

```mermaid
sequenceDiagram
    participant U as User
    participant UI as Kotlin UI
    participant SAF as SAF
    participant JNI as JNI Bridge
    participant RS as Rust Core

    U->>UI: Tap Open
    UI->>SAF: Launch file picker
    SAF-->>UI: URI + permissions
    UI->>JNI: openFile(uri, fd)
    JNI->>RS: file_open(fd)
    RS->>RS: mmap + detect encoding
    RS->>RS: Create Document (rope)
    RS-->>JNI: document_handle (Long)
    JNI-->>UI: DocumentWrapper
    UI->>JNI: getVisibleLines(handle, start, end)
    JNI->>RS: get_lines(handle, range)
    RS-->>JNI: line data (UTF-16)
    JNI-->>UI: String[]
    UI->>UI: EditorView.draw()
```

### Editing text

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
    EV->>EV: invalidate() → redraw
```

## Module Details

### Rust Core (`core-rs/`)

```
core-rs/
├── Cargo.toml
├── src/
│   ├── lib.rs              ← crate root, re-exports
│   ├── document.rs          ← Document struct: rope + metadata
│   ├── buffer.rs            ← rope operations, line/offset conversions
│   ├── undo.rs              ← UndoManager: grouped operation stack
│   ├── search.rs            ← SearchEngine: plain + regex, cancellable
│   ├── io.rs                ← FileIO: encoding detection, mmap, save
│   ├── jni_api.rs           ← all #[no_mangle] JNI exports
│   └── highlight/
│       ├── mod.rs           ← Highlighter trait, token types
│       ├── json.rs          ← JSON lexer
│       ├── markdown.rs      ← Markdown lexer
│       ├── xml.rs           ← XML/HTML lexer
│       ├── yaml.rs          ← YAML/INI lexer
│       ├── shell.rs         ← Shell script lexer
│       ├── python.rs        ← Python lexer
│       ├── javascript.rs    ← JavaScript lexer
│       ├── kotlin_java.rs   ← Kotlin/Java lexer
│       └── c.rs             ← C lexer
```

**Key types:**

| Type | Description |
|------|-------------|
| `Document` | Owns a `ropey::Rope`, `UndoManager`, file metadata (encoding, line ending, path) |
| `UndoManager` | Stack of `EditGroup`s. Each group has a list of `Edit` operations. Auto-groups by time proximity. |
| `SearchEngine` | Takes a `&Rope`, pattern, flags. Returns matches as `(start, end)` pairs. Cancellable via `AtomicBool`. |
| `Highlighter` | Trait with `fn tokenize_line(line: &str, state: &mut LineState) -> Vec<TokenSpan>`. Each language implements it. |
| `TokenSpan` | `{ start: u32, end: u32, kind: TokenKind }` — theme-agnostic |
| `FileIO` | Static functions: `open(fd) -> Document`, `save(doc, fd, encoding)`, `detect_encoding(bytes)` |

### Kotlin App (`app/`)

```
app/
├── ui/
│   ├── MainActivity.kt         ← single activity, hosts editor + dialogs
│   ├── HomeScreen.kt           ← empty state, recent files
│   ├── TabSwitcherDialog.kt    ← list of open tabs
│   ├── SettingsActivity.kt     ← preferences
│   ├── KeyRowCustomizer.kt     ← drag-to-reorder key buttons
│   └── dialogs/                ← save prompts, go-to-line, pickers
├── editor/
│   ├── EditorView.kt           ← custom View: canvas drawing, touch, scroll
│   ├── GutterRenderer.kt       ← line number gutter
│   ├── SelectionManager.kt     ← selection handles, magnifier
│   ├── InputConnectionImpl.kt  ← IME bridge
│   ├── ExtraKeyRow.kt          ← scrollable key bar above keyboard
│   └── MatchHighlighter.kt     ← draws search match highlights
├── core/
│   ├── NativeLib.kt            ← JNI function declarations (external fun)
│   ├── DocumentWrapper.kt      ← Kotlin wrapper holding the Long handle
│   └── SearchBridge.kt         ← Kotlin coroutine → Rust search
├── data/
│   ├── DraftStore.kt           ← debounced draft persistence
│   ├── RecentFiles.kt          ← recent file list (DataStore)
│   ├── Settings.kt             ← app preferences (DataStore)
│   └── TabManager.kt           ← open documents, active tab, close rules
```

## Threading Model

```mermaid
flowchart LR
    subgraph Main["Main / UI Thread"]
        draw["EditorView.onDraw()"]
        input["InputConnection"]
        touch["Touch events"]
    end

    subgraph BG["Background (Coroutines)"]
        search["Search"]
        fileio["File open/save"]
        draft["Draft save"]
        highlight["Highlight (batch)"]
    end

    subgraph Rust["Rust (via JNI)"]
        rope["Rope (RwLock)"]
    end

    draw -->|"read lock"| rope
    input -->|"write lock"| rope
    search -->|"read lock + AtomicBool cancel"| rope
    fileio -->|"write lock"| rope
    highlight -->|"read lock"| rope
```

- **Main thread** reads visible lines (read lock) and inserts/deletes (write lock, fast — rope ops are O(log n)).
- **Background threads** do search, file I/O, and batch highlighting. They acquire read locks and are cancellable.
- Write locks are brief (single insert/delete), so they rarely contend with reads.

## JNI Boundary

All JNI functions are in `jni_api.rs`. They follow this pattern:

```rust
// NOTE: Rust 1.100+ requires #[unsafe(no_mangle)] instead of #[no_mangle]
#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_insert(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    offset_utf16: jint,
    text: JString,
) -> jint {
    std::panic::catch_unwind(|| {
        // Convert handle, do work, return result
    })
    .unwrap_or_else(|_| {
        env.throw_new("java/lang/RuntimeException", "Rust panic");
        -1
    })
}
```

**Offset convention:** All offsets crossing the JNI boundary are in **UTF-16 code units** (what Java/Kotlin `String` and Android IME use). Rust converts internally to rope char offsets.

## Theme System

Themes are data-only — a mapping from `TokenKind` to colors:

```kotlin
data class Theme(
    val name: String,
    val background: Int,
    val foreground: Int,
    val gutterBg: Int,
    val gutterFg: Int,
    val cursorColor: Int,
    val selectionColor: Int,
    val currentLineBg: Int,
    val matchHighlight: Int,
    val tokenColors: Map<TokenKind, Int>  // keyword, string, comment, number, etc.
)
```

Built-in themes: **Light**, **Dark**, **AMOLED Black**, **Follow System**.

## UI Architecture & Specification

For complete UI component design, header layout, dual-pill tab behavior, pick-list bottom sheets, docked keyboard bars, semantic color roles, and interaction rules, see [UI_SPEC.md](file:///Volumes/Workspace/Projects/texto/UI_SPEC.md).

