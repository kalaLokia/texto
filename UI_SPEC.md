# UI_SPEC.md: editor UI (final)

This file is the single source of truth for the UI. It replaces all earlier
UI notes. Core logic (buffer, search, files) is NOT changed by this spec.

How to use: implement one numbered section at a time. Each section lists
only its own component. If two sections seem to disagree, the section
that OWNS the component wins (for example, the tab list is owned by
section 3 only).

Symbols in the ASCII mocks: `*` = unsaved dot, `[P|E]` = pencil/eye mode
toggle, `[S]` = save icon, `[...]` = overflow (three dots), `[v]` = list
chevron.

## 0. Decisions already made (do not revisit)
- Tab list opens from the TOP as a dropdown panel under the header.
- Pick-lists (Syntax, Encoding, Line ending) are BOTTOM sheets.
- Go to line and Find/Replace are bars docked above the keyboard.
- Undo and Redo live only in the key row (not in the overflow menu).
- One accent color across the app: the existing purple. Teal is removed.
- All popups use theme colors, never the default Material gray.

## 1. Theme and colors
Define these roles once and use them in every screen. Light, Dark, and
AMOLED themes each provide a value for every role.
- background, surface, surface-popup, outline
- text-primary, text-secondary, text-muted
- accent (the existing purple), on-accent
- danger, warning (the orange unsaved dot)

Rules:
- Accent is ONLY for: cursor, selected pill/row/segment, primary button,
  accent text actions ("+ New tab"). Nothing else.
- Icons and normal text use text-primary or text-secondary. No teal or
  purple icons.
- The unsaved dot uses warning (orange).
- Sentence case everywhere ("Syntax highlighting", "Plain text").
- Scrim behind any popup: 50% black.
- Corners: sheets and panels 14 to 16dp, dialogs 16dp, controls 8dp.

## 2. Header (owner: top bar)
One row, about 48dp tall, edge to edge.

```
+--------------------------------------------------+
| [todo.txt *][server.log][v]   [P|E]  [S]  [...]  |
+--------------------------------------------------+
```

Left to right:
1. Tab area (takes all remaining width):
   - Active pill: file name (medium weight), unsaved dot if modified,
     faint accent background, 2dp accent underline. Read-only files show
     a lock icon before the name.
   - Second pill (only if 2 or more tabs): the NEXT tab in list order, or
     the PREVIOUS tab when the active one is last (then it appears on the
     LEFT of the active pill). Muted text, hairline border.
   - List chip: chevron (down when closed, up when the list is open).
     Shows the total tab count only when there are 3 or more tabs.
2. Mode toggle: two segments [pencil | eye]. The active segment is filled
   with accent. Hidden for read-only files.
3. Save icon: shown only while the document has unsaved changes.
   Untitled documents open Save As.
4. Overflow (three dots), see section 5.

Layout rules:
- File names truncate with an ellipsis. The active pill keeps at least
  96dp. If the second pill would be under 60dp, hide it (the chip still
  opens the list).
- 1 tab: no second pill, the chip shows only a chevron.
- Touch targets are at least 48dp, even if the visual is smaller.
- No second header row and no tab strip.

Interaction:
- Tap the second pill: switch to that tab.
- Tap the active pill or the chip: toggle the tab list (section 3).
- Swipe left or right on the tab area: next or previous tab in list order.
  Do NOT bind swipes on the editor text (conflicts with selection and
  horizontal scroll).
- Hardware keyboard: Ctrl+Tab next, Ctrl+Shift+Tab previous.
- Pressed state only while pressing. No lingering gray highlight over the
  title.

Header states for reference:
```
1 tab        [notes.txt][v]            [P|E] [...]
2 tabs       [todo.txt *][server.log][v] [P|E] [S] [...]
4 tabs       [todo.txt][server.log][4v]  [P|E] [...]
last active  [server.log][config.ini][4v] [P|E] [...]
read-only    [lock hosts][todo.txt][v]       [...]
too narrow   [todo.txt *][4v]           [P|E] [S] [...]
```

## 3. Tab list (owner: dropdown panel)
Opens under the header, over the editor.

```
+--------------------------------------------------+
| [todo.txt *][server.log][3^]   [P|E]  [S]  [...] |
+--------------------------------------------------+
| 3 tabs                         Drag to reorder   |
|--------------------------------------------------|
|#| todo.txt *          (active, accent bar)    [x]|
|   Internal / notes                               |
|#| server.log                                  [x]|
|   Download                                       |
|#| Untitled 2 *                                [x]|
|   Not saved                                      |
|--------------------------------------------------|
| + New tab                                        |
+--------------------------------------------------+
   (rest of the editor is dimmed with a 50% scrim)
```
`#` = drag handle (grip icon).

- Slides down from the header. Dismiss by tapping the scrim, pressing
  back, or tapping the chip again. Bottom corners 14dp. Themed
  surface-popup.
- Panel header: "N tabs" left, "Drag to reorder" hint right (muted).
- Row height 56dp: drag handle on the left, file name, unsaved dot if
  modified, sub-line (folder for saved files, "Not saved" for untitled),
  and ONE close icon on the right (48dp touch target). No other X
  anywhere in the panel, including the header.
- Active row: faint accent background and a 3dp accent bar on the left.
  Do not recolor the text.
- Last row: "+ New tab" in accent text with a plus icon.
- Tap a row: switch to that tab and close the panel.
- Reorder: drag the handle (or long-press the row). A dashed placeholder
  marks the drop position. The saved order is the order used by swipe,
  Ctrl+Tab, and the second pill.
- Max height 60% of the screen. The list scrolls.

## 4. Tab behavior (owner: tab logic)
- New tabs are added at the END of the list and become active. Opening a
  file that is already open switches to its tab.
- Closing the active tab activates its right neighbor, or the left one if
  it was last.
- Close rules:
  - Unmodified file: close silently.
  - Modified file: confirm dialog (section 10).
  - Untitled and empty or only whitespace/blank lines: close silently.
  - Untitled with real content: confirm dialog (section 10).
- Tab order persists across restarts together with the drafts.

## 5. Overflow menu (owner: menu)
Popup menu anchored under the overflow button. Width fits content (about
180dp).

```
+------------------+
| New tab          |
| Open             |
| Save as          |
|------------------|
| Find             |
| Replace          |
| Go to line       |
|------------------|
| Document         |
| Settings         |
+------------------+
```
- Exactly these 8 items.
- Do NOT include Undo, Redo, Cut, Copy, Paste, Theme, Encoding, Line
  ending, or Syntax as separate rows.
- "Document" opens a bottom sheet with three rows, each showing its
  current value on the right: Encoding (UTF-8), Line ending (LF), Syntax
  (Plain text). Tapping a row opens the matching sheet from section 7.
- Theme lives in Settings.
- Show shortcut hints (Ctrl+T and so on) only while a hardware keyboard
  is connected.

## 6. Status bar (owner: bottom info line)
```
| Ln 3, Col 19 | UTF-8 | LF | Plain text |
```
- About 28dp tall, 11 to 12sp. Ln/Col in monospace, the rest in the sans
  font. Thin vertical separators.
- Items in order: Ln/Col, Encoding, Line ending, Language.
- Each item has a pressed state and a tap area at least 40dp tall:
  - Ln/Col: opens the Go to line bar (section 8).
  - Encoding: opens the Encoding sheet.
  - Line ending: opens the Line ending sheet.
  - Language: opens the Syntax sheet.
- While text is selected, Ln/Col is replaced by "12 chars selected".
- When space is tight, drop Language first, then Encoding.
- Can be hidden in Settings.

## 7. Pick-list sheets: Syntax, Encoding, Line ending (owner: bottom sheets)
Common sheet style:
- Bottom sheet, top corners 16dp, drag handle, 50% scrim. Tap the scrim
  or swipe down to dismiss. No "Cancel" button.
- Height fits content, max 60% of the screen, the list scrolls.
- Row height 52dp: label on the left, a check icon on the right for the
  current choice. No radio buttons.
- Tapping a row applies it immediately and closes the sheet.

```
+--------------------------------------+
|              ------                  |
| Encoding                             |
| [ Reopen with | Convert to ]         |
| Reload the file, reading it with     |
| the encoding you pick.               |
|--------------------------------------|
| UTF-8                            ok  |
| UTF-16 LE                            |
| UTF-16 BE                            |
| Latin-1 (Windows-1252)               |
+--------------------------------------+
```

7a. Syntax highlighting
- Rows: Auto-detect, Plain text, Rust, Kotlin / Java, Python,
  JavaScript, C / C++, JSON, Markdown, XML / HTML, YAML / INI, Shell.
- Choosing Auto-detect clears the manual override.

7b. Encoding
- Two-segment control at the top: "Reopen with" and "Convert to", with one
  helper line that changes with the segment:
  - Reopen with: "Reload the file, reading it with the encoding you pick."
  - Convert to: "Keep the text and save it in the encoding you pick."
- Untitled documents: hide "Reopen with" and start on "Convert to".
- Reopen with on a document with unsaved changes asks for confirmation
  first (it discards them).
- Convert to marks the document as modified.

7c. Line ending
- Rows: LF (Unix and macOS), CRLF (Windows), CR (Classic Mac). The
  description sits under the label in secondary text.
- Changing it marks the document as modified.

## 8. Go to line bar (owner: line jump)
Docked directly above the keyboard (never a centered dialog).
```
+--------------------------------------+
| [ Line, or line:col        ] [Go] [x]|
| File has 1,204 lines                 |
+--------------------------------------+
|             number keyboard          |
```
- Numeric keyboard that also allows ":".
- Placeholder "Line, or line:col". Go is the single primary button. X
  closes the bar. Enter on the keyboard also runs Go.
- Helper text: "File has N lines" ("File has 1 line" for one line).
- A number past the end jumps to the last line.

## 9. Find and Replace bar (owner: search UI)
Docked directly above the keyboard. The key row is hidden while this bar
is open.
```
+--------------------------------------+
| [ pattern            ] 2/3  [^] [v]  |
| [ replacement        ] [Replace][All]|
| [Aa] [Word] [.*]               [x]   |
+--------------------------------------+
```
- Find row first, with match count and previous/next. The replace row
  appears only when Replace is chosen (Ctrl+H or the menu).
- Toggles: case (Aa), whole word (Word), regex (.*). Active toggle uses
  accent.
- Invalid regex: red outline on the field and an inline message under
  it, for example "Unclosed group. Check your pattern."
- Matches in the visible text are highlighted.
- Ctrl+F opens Find, Ctrl+H opens Replace, F3 and Shift+F3 jump to
  next and previous.

## 10. Confirm dialogs (owner: close prompts)
Centered dialog, 16dp corners, surface-popup, 50% scrim.
- Modified file: title "Save changes?", body "Your edits to {name}
  aren't saved yet." Buttons stacked: Save (primary), Discard, Cancel.
- Untitled with content: title "Save this note?", body "It hasn't been
  saved to a file." Buttons: Save as (primary), Discard, Cancel.
- Discard uses the danger color for its text. Only one primary button.

## 11. Empty document (owner: editor placeholder)
```
|  1 | Start typing, or open a file         |
```
- Faint placeholder text on line 1 while the document is empty.
- No unsaved dot until the user types something.

## 12. Key row (owner: extra keys)
- Shown only in edit mode while the keyboard is open. Directly above the
  keyboard, below the status bar. Hidden in view mode and while the Find
  or Go to line bar is open.
- Default keys: Tab, Ctrl, Alt, arrows, Home, End, Del, PgUp, PgDn, Undo,
  Redo, Find. Scrolls horizontally.
- Ctrl and Alt are sticky: tap once for the next key, double-tap to lock.
- Del deletes forward.
- Customizable in Settings (show/hide and reorder). Symbol keys are
  off by default.

## 13. View mode and read-only (owner: mode rules)
- View mode: no keyboard, no key row, tapping text never opens the
  keyboard.
- Read-only files open in view mode, show a lock icon next to the file
  name, and the mode toggle is hidden.
- Setting: "Open files in view mode" (off by default).

## 14. Edge to edge (owner: insets)
- Respect system bar and gesture insets. The status bar line and the key
  row must never sit under the system navigation bar.
- Dialogs and sheets extend behind the gesture bar and pad their content
  by the inset.

## 15. Full screen reference (edit mode, 2 tabs, keyboard open)
```
+--------------------------------------------------+
| [todo.txt *][server.log][v]   [P|E]  [S]  [...]  |
+--------------------------------------------------+
|  1 | Buy milk                                    |
|  2 | Call plumber                                |
|  3 | Send invoice to Ravi|                       |
|  4 | Book train tickets                          |
|  5 | - check platform                            |
|  6 | - carry ID                                  |
+--------------------------------------------------+
| Ln 3, Col 19 | UTF-8 | LF | Plain text           |
+--------------------------------------------------+
| Tab Ctrl Alt <- ^ v -> Home End Del Undo Redo    |
+--------------------------------------------------+
|                 system keyboard                  |
+--------------------------------------------------+
```

## 16. Remove from the current code
- Boxed tab count button.
- Teal eye icon and teal active tab title.
- The old tab panel header X (it duplicates the row close icon) and the
  stuck gray highlight over the title.
- Default Material gray dialogs for Syntax, Encoding, Line ending.
- The centered Go to line dialog.
- Overflow items: Undo, Redo, Cut, Copy, Paste, Theme, Syntax Highlighting,
  Encoding, Line Ending.
- Title Case labels.

## 17. Acceptance checklist
- [x] Every popup uses the same surface, scrim, and corners, in all three
      themes.
- [x] Only one accent color appears anywhere.
- [x] Header shows the correct pills for 1, 2, 4 tabs, last-tab-active,
      read-only, and narrow widths.
- [x] Swipe on the header changes tabs in list order. Editor text swipes
      do not.
- [x] Reordering the tab list changes swipe and second-pill order.
- [x] Overflow menu has exactly 8 items.
- [x] Each status bar item opens the correct sheet or bar.
- [x] Go to line and Find bars are never covered by the keyboard.
- [x] Save icon appears only when the document has unsaved changes.
- [x] Nothing overlaps the system navigation bar.
- [x] Double tap selects word, triple tap selects line.
- [x] Tap gutter line number selects line, tap again deselects, drag selects lines passed over.
- [x] Hardware Ctrl+L selects the current line.
- [x] Selection toolbar priority: Cut, Copy, Paste, Select all, Select line.
- [x] Cursor toolbar priority: Paste, Select line, Select all.

## 18 (amendment). Select line and quick selection

Toolbar items, in priority order (the system moves the last ones into its
"..." overflow if space runs out):
- Selection toolbar: Cut, Copy, Paste, Select all, Select line
- Cursor toolbar: Paste, Select line, Select all

Select line:
- Selects the whole logical line the cursor is on, from the line start up
  to and including the line break. With word wrap on, it selects the
  whole logical line, not one visual row.
- If a selection already spans lines, Select line extends it to cover
  full lines at both ends.
- Line start and end come from the Rust document's line index (offsets
  only, no text copied across JNI).

Quick selection gestures (no toolbar needed):
- Double tap: select the word.
- Triple tap: select the line.
- Tap a line number in the gutter: select that line.
- Drag along the gutter: select all lines passed over.
- Tap a gutter line number again: deselect.

Hardware keyboard: Ctrl+L selects the current line.
- [x] Double tap selects word, triple tap selects line.
- [x] Tap gutter line number selects line, tap again deselects, drag selects lines passed over.
- [x] Hardware Ctrl+L selects the current line.
- [x] Selection toolbar priority: Cut, Copy, Paste, Select all, Select line.
- [x] Cursor toolbar priority: Paste, Select line, Select all.

---

## 19 (amendment). Header, Tab Constraints, More Menu & First Start Polish

### Bottom Status Bar
- Status items (`Ln/Col`, `Encoding`, `Line ending`, `Language`) are right-aligned.
- [x] Bottom status bar right-aligned.

### Overflow Menu & Header Actions
- Save moved from header into the 8-item More menu (with Ctrl+S shortcut). Disabled/greyed out when clean, enabled when modified.
- Document option removed from More menu (encoding, line endings, and syntax accessible directly from bottom status bar).
- Edit/View mode toggle condensed into a single 36dp toggle icon button (`[pencil]` when editing, `[eye]` when viewing) to free header space.
- [x] Save moved to More menu.
- [x] Document removed from More menu.
- [x] Single Edit/View mode toggle button.

### Long Press on Empty Document
- Long press on empty/new document with clipboard content shows floating action mode with only the **Paste** button anchored near touch location.
- [x] Long press on empty document shows Paste when clipboard has text.

### Tab Constraints & Lifecycle
- Tab has a maximum allowed fixed length (~180dp single tab, ~110dp dual tabs) preventing header overflow.
- If document title is long (> 14 characters), second tab pill drops from header and editor relies on tab counter chip.
- Tab counter chip (`chipTabList`) is ALWAYS shown whenever `tabCount > 1`.
- Small close button `[x]` on the right of each header tab pill.
- Subtitle in tab list shows real file path for opened files (never internal draft cache location), and shows `"Draft"` for untitled/draft tabs.
- Long tab titles marquee smoothly in the dropdown tab list.
- Unsaved drafts are deleted immediately upon closing the tab unsaved.
- Reopening the app restores previously unclosed tabs with their content.
- [x] Tab max length and dual-tab drop on long titles.
- [x] Tab counter always present when tabs > 1.
- [x] Small close button on tab pills.
- [x] Real file path / Draft display and draft cleanup on close.
- [x] Marquee for long titles in tab list.

### First Start Onboarding
- When app opens for the first time with a clean start (no saved drafts), it starts with an empty untitled document in plain text.
- Clean, non-intrusive tips are showcased on the empty page, and disappear as soon as typing begins.
- [x] First start clean untitled page in Plain text.
- [x] Onboarding tips dismiss on typing.
