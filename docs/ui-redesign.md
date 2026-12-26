# Texto UI redesign specification

**Approved design.** Adaptive joined tabs with a full-page tab manager. This document defines behavior and defaults. Gallery examples illustrate these decisions. Deferred options are listed separately at the end.

The baseline is source revision `6056454`, supplemented by a Pixel 9a emulator review using an existing debug build and a synthetic CSV. Visual observations describe that device and build.

Preserve explicit saving, private recovery drafts, undo, read-only protection, external opens in View, offline operation and quick access to the document. Keep controls reachable with one hand. Large files should remain usable while work is pending. Avoid full-document scans during scrolling or typing.

## Finalized decisions

### Themes and visual simplicity

Use **Follow System** by default. Follow Android between Light and Dark. Show **Use AMOLED for system dark mode** only under Follow System, off by default. When enabled, pair Light with AMOLED. Manual Light, Dark and AMOLED choices stay fixed. In Appearance, use a Theme sheet with swatches, a checkmark and the current effective theme under Follow System. Update the live preview immediately.

**Theme palette.** Validate contrast and state visibility on real surfaces before implementation sign-off. The earlier emulator review showed a light canvas with dark bars and low-contrast system icons.

| Color role | Light | Dark | AMOLED |
| --- | --- | --- | --- |
| Editor and gutter | `#FFFFFF` | `#17171A` | `#000000` |
| Bars | `#F5F5F8` | `#222226` | `#000000` |
| Floating surfaces | `#FFFFFF` | `#2B2B30` | `#171719` |
| Primary text | `#202124` | `#ECECF0` | `#E8E8EC` |
| Secondary text | `#62636D` | `#A9A9B4` | `#A5A5AF` |
| Accent | `#7046BC` | `#C4A7FF` | `#C4A7FF` |
| Current line | `#F2F2F7` | `#29292F` | `#151518` |
| Dividers | `#E2E2E8` | `#36363C` | `#26262B` |

- **Continuity.** Apply changes immediately without restart or startup flashes. Preserve tab order, active document, cursor, selection, viewport and keyboard state. Coordinate the canvas, bars, extra keys, search, tab manager, Settings, dialogs and sheets. Match system icon contrast to the background. Respect the installed keyboard’s appearance and the Reader’s independent preference.
- **Color.** Use violet or lavender for active cues, primary actions and focus. Use orange for modified documents, amber for matches and warnings, coral for errors and destructive actions, and green for confirmed success. Use white on filled Light theme purple and dark `#202124` on filled Dark and AMOLED lavender. Pair meaning with text, shape, icons or accessible state labels. Adapt syntax contrast to each background while keeping token meanings consistent.
- **Surfaces.** Use spacing and subtle changes in brightness to separate content, bars and floating controls. Keep borders neutral and sparse. Reserve shadows for floating menus and dialogs. Preserve true black behind AMOLED content with near-black raised surfaces.
- **Controls.** Prefer consistent monochrome outline icons, compact visual controls and generous touch areas. Keep secondary descriptions short. Use temporary contextual feedback and keep typing immediate. Follow the [motion and accessibility guidance](#global-polish-and-accessibility).
- **Tab manager.** Use quiet file-type outlines, subdued grips and close icons, and whitespace between list rows. Tint only the active document in normal browsing. Preserve the pin, modified dot and small draft button.
- **Editor.** Keep the joined tab accent thin, the active line subtle and the right-aligned status compact. Use neutral key fills and inset fields with a slightly lighter focused border in dark themes. Accent active modifiers and tools. Keep the overflow shortcut icons unboxed, with three quiet group dividers. Accent Save only for a modified writable document.
- **Settings.** Group the eight index categories into two inset surfaces of four in the documented order. Use monochrome icons and short summaries without additional headings or decorative color. Reserve accent section labels and active controls for detail pages.

#### Light theme contrast

Keep the existing Light surfaces and violet accent. Use the following opaque foregrounds for small text. Avoid reducing the opacity of line numbers, status values and available actions.

| Role | Foreground | Lowest contrast across canvas, bars and current line |
| --- | --- | --- |
| Plain text and punctuation | `#202124` | 14.43:1 |
| Comments, ordinary line numbers and status labels | `#62636D` | 5.34:1 |
| Keywords, Markdown headings, active line number and enabled Save accent | `#7046BC` | 5.72:1 |
| Numbers, booleans and Mixed warning text | `#895100` | 5.81:1 |
| Property names and links | `#165C92` | 6.32:1 |
| Strings and success text | `#12674D` | 6.12:1 |
| Errors and destructive actions | `#A32937` | 6.42:1 |
| Modified dot | `#B45309` | 4.50:1 |

These ratios use the solid colors above. Target at least 4.5:1 for normal text and 3:1 for essential control boundaries and focus indicators. Use neutral styling and disabled semantics for unavailable actions. Verify text over selections, search highlights and wrapped-line bands separately. Use a contrasting foreground on a highlight when a syntax color would be hard to read. On the Light selected tab surface (`#EBE3FC`), the modified dot reaches 4.05:1. Keep the brighter orange in Dark and AMOLED.

### Global polish and accessibility

**Spacing and shape.** Use a 4 dp grid. Leave 4–8 dp between related controls, 12 dp between an icon and its label, 16 dp at page edges and 20–24 dp between sections. Keep the editor gutter independent of page margins.

| Element | Default dimensions |
| --- | --- |
| Icons and touch areas | Draw icons at 20–24 dp. Use non-overlapping targets of at least 48 × 48 dp for actions including close and extra keys. The visible glyph may be smaller. Reserve space for the entire target before calculating how many keys or titles fit. The compact status bar is a deliberate exception. |
| Header and rows | Start the editor header and single-action menu rows at 48 dp high and two-line rows at 64–72 dp. Grow with content. |
| Corners | Use 8 dp for small controls and keys, 12 dp for inputs and menus, 16 dp for grouped settings and 20–24 dp for sheets and dialogs. Keep search fields fully rounded. |
| Draft button | Use a 40 × 40 dp square with 8 dp corners, a centered plus and a 48 × 48 dp target. Leave enough end padding to scroll the last item clear of it. |

- **Text and focus.** Follow Android font scaling for the interface. Check up to 200%. Keep the editor text size independently adjustable. Let rows grow, wrap summaries and stack dialog actions before truncating essential text. Preserve distinguishing filename suffixes and extensions. Scroll extra keys horizontally. Show keyboard focus and distinguish pressed, selected, locked and unavailable states across all themes.
- **TalkBack.** Expose the canvas text, caret, selection and permitted editing actions in reading order without loading the entire file. Label icon actions and identify each file, its modified, selected and read-only states where applicable. Provide tooltips for unfamiliar icons. Announce completed searches, replacements and failures without interrupting every keystroke.
- **Alternative input.** Use keyboard and accessibility actions for gesture equivalents. Offer Move up and Move down for reordering tabs, keys and tools, respecting pinned groups. Use existing controls for tab switching. Avoid duplicate visible menu entries for shortcuts. Respect right-to-left interface direction while preserving source text and logical positions. Keep a logical focus order and return focus to the invoking control on dismissal.

**Motion and feedback**

| Interaction | Treatment |
| --- | --- |
| Tab switch, menu, mode and quick tools | About 150 ms. Use a short directional tab transition, a subtle menu fade and scale, an icon crossfade or a tools row expansion. Fade the save check quietly. |
| Sheets and Find results | About 200 ms for bottom entry or a change of panel height. Follow the finger during a drag. Use standard Android navigation in Settings. |
| Typing, caret and selection | Respond immediately. Keep syntax updates still. Avoid bounce, glow and decorative blur. |

Respect reduced or disabled motion. Show the final state immediately and retain meaningful feedback, including the timed Undo action. Honor device haptics for drag start, long-press and modifier lock only. Avoid extra vibration on typing, switching tabs, saving or opening menus. Keep density and motion tied to system preferences.

### Landscape and window changes

Adapt to the usable window after system bars, cutouts, hinges and keyboard insets. Preserve joined tabs and both header swipe directions. Keep the document full width in ordinary editing.

- **Typing.** In wide, short windows, share a row between scrollable extra keys on the left and right-aligned status on the right when both fit. Keep the wrench at the end of the keys. Preserve the optional upper row and temporary tools. Fall back to separate rows when cramped. Keep the caret and active selection handle clear of controls and docked or floating keyboards with minimal scrolling.
- **Find.** In wide split results, give the editor about 60% on the left and matches 40% on the right. Keep one docked Find bar below with a single options button. Tapping a match updates the editor. Closing results restores full width. Use stacked results in narrow windows.
- **Large screens.** Allow more grid columns and constrain list width. Show Settings categories beside the detail page when space permits. Center the Reader column and width-limited dialogs. Keep anchored popups inside the usable area. Avoid persistent editor sidebars and extra toolbars.
- **Continuity.** Across rotation, resizing, folding and resume, retain the active file, mode, logical reading position, caret, selection, tool, query, filters, results position and pending dialogs. Keep dialogs stable while the keyboard moves. Recheck permissions before resuming an edit. Preserve input composition during highlighting, statistics and recovery. Never repeat a save or replacement when restoring a pending dialog.

### Editor and adaptive joined tabs

Keep tabs and actions in a **single header row**. The tab strip moves on the left. The square tab count, View/Edit or lock control and overflow stay fixed on the right, in that order. Use a slightly lighter tone behind the controls in dark themes and a subtle tonal shift in Light. Blend the trailing edge of the strip into that surface over a short distance. Keep the controls, active title, close button and modified dot clear of the fade. Avoid a hard divider or a separate floating toolbar.

**Adaptive width.** Replace the current 14-character cutoff with measured text widths at the current font scale. Reserve space for the fixed controls, including extra count digits, then fit the active title, modified indicator and close target. Give spare width to the next tab in swipe order. Show at most two titles regardless of the total tab count.

| Situation | Header behavior |
| --- | --- |
| One open file | Use the available title area for that file. Omit the neighboring edge. |
| Short active name | Size the active tab to its content and comfortable tap targets. Let the neighbor use the remaining space for its full name when possible. |
| Part of the neighboring name fits | Shorten the neighbor first. Show a tappable title only while it remains identifiable and has a full touch target. |
| Long active name or insufficient space for a second title | Keep a narrow, rounded sliver of the neighboring tab visible whenever the strip is enabled and multiple files are open. Leave the sliver unlabeled and use it as a swipe cue only. Truncate the active name in the middle as needed, preserving the beginning, distinguishing suffix and extension. |

- Join the active tab to the editor with a thin top accent. Give the neighbor a quieter surface. Put an orange dot **before** each visible modified filename. Show × only on the active tab, with a separate touch target. Keep the count free of modified dots. When the tab strip is disabled, follow the [minimal header rules](#tabs-and-navigation).
- **Swipe left or right** across the tab area, including with the keyboard open. Left advances, right goes back and both wrap at the ends. While held, slide the outgoing tab with the finger and reveal the incoming title from the corresponding side. Keep the controls stationary and the current document in place until release.
- On release, settle on the destination after a deliberate swipe. A short drag or sliding back to the start cancels. Preserve the original editing state on cancellation. A drag never triggers × or a tab tap. Keep document scrolling independent. Respect reduced motion when settling.
- Keep **Save** and **Save as** in the editor’s three-dot menu only. No standalone save control in the header, document, status bar, extra keys or tab manager. Preserve hardware shortcuts and unsaved-change prompts.

**Empty documents.** Start a new draft ready to type with the keyboard open, a caret at line 1, column 1 and a quiet “Start typing…” hint. Leave the canvas clear of welcome panels, buttons and recent files. Respect View and read-only modes for empty existing documents. Disable unavailable actions. For close behavior see [Save dialogs, error feedback and recovery](#save-dialogs-error-feedback-and-recovery).

### View, Edit and read-only files

Use one fixed control between the tab count and overflow. For writable files the icon shows what tapping will do. Keep the existing active-tab accent, with no second stripe or permanent mode label. A tap always switches between source modes, including for Markdown. Reader opens separately.

| State | Header control | Behavior |
| --- | --- | --- |
| View | Accent pencil | Tap to enter Edit and open the keyboard. On the first writable external open, briefly show “Tap to edit” below the pencil. For Markdown, combine this with the Reader hint. |
| Edit | Accent eye | Show the caret and current-line highlight. Tap the eye to enter View and hide the keyboard. Android Back can dismiss the keyboard while staying in Edit. |
| Read-only | Neutral closed lock | Tap for a compact popup anchored below the lock. “Texto can’t write to this file. To edit a copy, choose ⋮ → Save a copy.” Keep the action in overflow. No permanent warning or repeated toasts. |

- **Opening precedence.** Resolve the source identity first. If it is already open, focus that tab even for an external request. Keep its mode, edits, history and position. Recheck write access, with read-only restrictions always taking precedence. Newly opened external files start in View. New drafts start in Edit. Apply the opening preference only to newly opened writable files inside Texto.
- Remember the mode per tab. Preserve scroll position, cursor, selection, undo history and unsaved edits across switches. Changing modes never saves or discards edits. Keep header swiping available in every state.
- Keep Find, Go to line, wrap, line numbers, native selection, copying and eligible Markdown reading available in all states. In View and read-only, tapping the document never opens the keyboard. Search and navigation fields can still request it.
- Only writable Edit allows text or format changes. Hide extra keys and editing tools elsewhere, disable Replace and block mutations through shortcuts, clipboard and input methods. Allow saving existing changes in writable View. For protected files, keep Save disabled and allow a copy to a different destination.
- Give each icon a generous touch target. Announce the current state and action through TalkBack, such as “View mode, switch to Edit” or “Read-only, show details”.

### Editor overflow — hybrid quick-action popup

Open a rounded popup directly below the editor’s top-right three-dot button. Use a graphite surface in dark mode, subtle dividers and labeled icons. Keep the groups in this order.

| Group | Actions and behavior |
| --- | --- |
| File shortcuts | One horizontal row with icons above **New**, **Open**, **Save** and **Save as**. New creates an empty draft. Open launches the Android file picker. Save as lets the user choose a destination. |
| Navigation | **Find**, **Replace** and **Go to line** open their respective docked controls. Replace opens with the replacement field expanded. |
| Display | **Word wrap** and **Line numbers** have switches showing their current state. Include **Read as Markdown** first for eligible files and **Document format** when the status bar is hidden. Apply switch changes immediately behind the popup, keep it open and skip confirmation toasts. |
| More | **Text tools** opens the full tools sheet in writable Edit mode, including when the keyboard is closed. **File info** opens the document information sheet. Include **Reload** before Settings for existing sources. **Settings** opens application settings. |

- Give Save a subtle lavender accent for a modified writable document. Dim and disable it when unchanged. Saving an untitled draft opens the destination picker.
- For read-only files, disable Save and relabel Save as to **Save a copy**. Disable Replace whenever editing is unavailable, including View mode.
- Show relevant shortcut hints when a hardware keyboard is connected.
- Allow internal scrolling when space is limited, including with the keyboard open. Dismiss on outside tap or Android Back. Preserve the cursor, selection and reading position across dismissal and display changes.

### File info — expandable sheet

Open a compact bottom sheet from **⋮ → File info**. Keep the document visible. Tap **Show details** or swipe up to expand. **Hide details** or a downward swipe collapses it. Restore keyboard visibility, caret, selection and scroll position on dismissal.

- **Summary.** Show the filename and location with separate copy controls. Tap a shortened location to reveal it. Copy the complete available value. Show saved or unsaved state, logical line count, stored file size, current encoding, line endings and syntax. Explain read-only access with a lock. Keep format values read-only here and use the status bar for changes.
- **Recovery.** Label the last successful private text snapshot separately from the source modification time. A metadata update alone cannot advance this timestamp. Identify recovered edits as unsaved. On failure show a warning and the last confirmed recovery time if known.
- **Current text.** When expanded, show Lines, Words and Characters side by side, including unsaved edits. Use the counting rules in [Status bar and pickers](#status-bar-and-pickers). Show available values immediately. Compute expensive counts in the background on expansion and discard stale results if the document or revision changes.
- **Source and format.** Show storage location, access, last modified time, exact stored byte size, BOM presence and final newline presence where relevant. For mixed endings, show amber **Mixed** and available LF, CRLF and CR counts. Offer **Open folder** only where supported. Omit unavailable provider details and never invent a filesystem path.
- **Untitled drafts.** Show “Not saved to a file yet” and omit source-only fields. Keep text statistics and recovery status available. Leave Save, Save as, Reload and destructive actions outside File info.

### Status bar and pickers

Keep the existing 28 dp height, 11 sp labels at normal scale and right alignment. Preserve the full row height for taps and allow growth only if scaled text would clip.

| Status item | Finalized interaction |
| --- | --- |
| Line and column or selection count | Open the single-row Go to Line bar described under editor controls. |
| Encoding | Open a bottom sheet with **Reopen with** and **Convert to**, an explanation of the selected operation, the current encoding, a checkmark for the proposed choice and an explicit action such as **Reopen with UTF-16 LE**. |
| Line ending | Open a compact popup anchored above the label. Highlight the active status item and check the current ending. Offer LF (Unix and macOS), CRLF (Windows) and CR (Classic Mac). |
| Syntax language | Open a searchable bottom sheet. Pin Auto-detect and the current language above the alphabetical list. Show extensions and search by language or extension. Open the keyboard only when the user taps Search. |

**Position and counts.** Use one-based logical lines and insertion columns in the status bar and Go to Line. A tab counts as one character regardless of display width. Each extended grapheme cluster, including an emoji sequence or letter with combining marks, advances one column. Wrapping never resets the column. Column 1 is before the first character. The last valid position on a line of N characters is N + 1. LF, CR and CRLF each begin one new line. A final line break creates an empty last line. Empty text has one line.

Count selected text and File info characters in extended grapheme clusters, counting CRLF once. Count touched logical lines, excluding a final line touched only at its start. Apply the same range to line commands. Use correct plurals. Keep UTF-16 offsets internal and compute large counts or conversions without blocking input.

**Limited width.** Use the full row for taps without overlapping adjacent controls. Keep position or selection readable, shorten language first and then group format controls behind **Document format**. Keep Mixed visible when applicable. When the status bar is disabled, put **Document format** in editor overflow with the same encoding, line ending and syntax pickers. Keep File info informational.

**Conditional tab shortcut.** Only consider a small tab count at the left of the status row for one-handed access when all four regular labels fit in full with ample spare width. Tap to open the existing tab manager. Keep the header counter authoritative, omit a second modified dot and drop the shortcut first when space tightens. Never increase bar height, compress labels or displace keys to fit it.

**Encoding.** Reopen with reads the original file again using the chosen encoding. Hide it for drafts without a source and apply the [reload safeguards](#reload-and-save-a-copy) before reloading. Convert to keeps the current text, marks a changed encoding as unsaved and uses it on the next explicit save. Disable conversion outside writable Edit.

**Mixed line endings.** When more than one ending type is present, show an amber **Mixed** label in place of a single ending. Explain in the popup that choosing a format will normalize all lines. Preserve the original mix unless the user explicitly confirms a target format. For uniform files, allow direct selection. A conversion marks the writable buffer as modified. Only an explicit save writes to the source. Allow normalization only in writable Edit.

**Syntax.** Distinguish automatic detection from a manual override. With Auto-detect checked, show the detected language beside it. For manual selection, check the chosen language or Plain text to disable highlighting. Changing syntax leaves document contents and dirty state unchanged.

Use graphite surfaces in dark mode, neutral borders, subtle selected rows and lavender checks or primary actions. Tapping outside or pressing Android Back dismisses the picker without disturbing the cursor, selection or scroll position.

### Full-page tab manager

Tapping the header counter opens a dedicated page from the top, replacing today’s dropdown. There is no page title, visible Back button or bottom sheet. Android Back returns to the editor.

| Location | Control and behavior |
| --- | --- |
| Top left | Square folder button opens the system file picker. |
| Top center | Three square icon buttons for Open files (outlined square with count), Recent files (history) and Search. Highlight the selected section. Search opens a separate page. |
| Top right | Three-dot menu with New file, Open file, Reopen last closed, Select tabs, Close saved tabs and Settings. Omit Save and Save as. |
| Bottom right | Small floating **square +** on Open files and Recent files. Use the draft button dimensions above and label it **New draft** for accessibility. Create an empty unsaved draft and enter Edit mode. No file is written. |

**Open files.** Use the grid or list chosen in Settings. Scroll the active tab into view on entry. Both layouts show filenames, a distinct active state, orange modified dots, individual close buttons and drag handles. Show the shortest parent path that distinguishes duplicate names. Grid cards include a short preview and folder or draft label. List rows include a file-type icon and folder or draft excerpt.

| Interaction | Behavior |
| --- | --- |
| Tap a row or card | Switch to that document in the editor. |
| Tap × | Close individually, including pinned tabs. Apply the standard unsaved-change prompts. |
| Drag the handle | Reorder within the pinned or unpinned group. Both layouts and left/right editor header swipes use the same order, including pinned tabs. Avoid swipe-to-close. |
| Long-press the row or card | Anchor a compact menu with Pin tab or Unpin tab, Select tabs, File info and Close others. Select tabs starts with this tab checked. Close others keeps this tab and all pinned tabs. |

**Pinning.** Show a small accent pin beside the name. Keep pinned tabs together at the beginning and restore pins with the session. Exclude them from Close saved tabs and Close others. Allow explicit selection for closing.

**Multiple selection.** In both layouts, replace the toolbar with an exit control, selected count and Select all. Replace handles with checkboxes, retain modified dots and hide individual close buttons and the floating +. Put Pin or Unpin and a count-specific Close action within thumb reach at the bottom. Back exits selection without acting. For mixed selections show **Pin** and pin only the unpinned items. Use **Unpin** when all selected items are pinned. Preserve relative order within the moved set. Closing an explicit selection includes selected pins.

**Closing and reopening**

- Disable unavailable manager actions. Close saved tabs targets unchanged, unpinned tabs only. For selections containing only unchanged files, close immediately and offer a brief Undo. Support Undo for individual saved tabs too. Reopen last closed restores the most recent eligible document, at its prior place in the order where practical. Never restore explicitly discarded text.
- For a batch containing unsaved work, summarize the total, modified count and affected filenames. Offer **Review changes**, **Close saved tabs only** with the eligible count when applicable, and **Cancel**. Keep modified files and drafts open when closing only saved tabs. Omit bulk discard. Apply the same review to Close others. Use a count of eligible unchanged files, including explicitly selected saved pins only for a selection-based close.
- Review changes uses the existing individual save prompts in order. Stop on cancellation or a failed save. Leave the affected and unresolved documents open. Recheck each tab before closing so newer edits stay protected. When the last tab closes, return to a blank draft ready to edit.

**Recent files.** Group chronologically by last access, independent of manual tab order. Show file type, name, parent folder, time and per-file overflow. Tap to reopen or switch to an existing tab. Never restore explicitly discarded edits.

- Offer Open, Copy path, Open folder where supported and Remove from Recents. Copy the complete available location. For a missing file offer Locate file or Remove from Recents.
- Use a history-removal icon for Remove from Recents. Remove only the entry and its remembered position. Offer a brief Undo for both. Preserve the source file, open tabs and private drafts.

### File and tab search

Open Search as a dedicated page from the tab manager. Search filenames and paths across open tabs and recent files.

- Replace the manager toolbar with a single fully rounded, neutral search field at the top. No purple outline, navigation icons from the manager or floating draft button.
- Put Back inside the field at the leading edge. Focus the query and open the keyboard on entry. Show a filled circular clear button inside the field only when text is present.
- Group matching Open files and Recent files separately. Show filenames and parent paths. Switch to an existing tab or reopen the selected recent file.
- Clear resets the query. Show a quiet empty state for no matches. Back restores the previous manager section and scroll position.

### Editor controls with the keyboard open

Keep the right-aligned status bar above the active tool. Find, Replace and Go to Line temporarily replace the extra keys. Restore the keys on dismissal when editing with the system keyboard open.

- **Typing.** Start with one horizontally scrollable row of customizable rounded keys. An optional upper row scrolls independently. Keep comfortable key widths as users add more keys. Keep Ctrl and Alt as labels, show literal programming characters and use icons for Tab, Shift, Undo, Redo and navigation. A single tap arms Ctrl, Alt or Shift for the next key. Double-tap to lock and tap again to release. Dim unavailable actions, highlight active modifiers and mark locked modifiers with a lock.
- **Default key order** from the start of the scrollable row is Tab, Ctrl, Alt, Undo, Redo, ←, ↑, ↓, →, Home, End, Del. Preserve existing custom layouts and order on upgrade. Apply the default to fresh layouts and explicit resets only. On first use, initialize the upper row with `{`, `}`, `[`, `]`, `(`, `)`, `/`, `#`.
- **Fixed Tools button.** Only the wrench stays fixed at the right end of the main row. Arrows and custom shortcuts scroll with the other keys. Where more keys remain, show part of the next key and soften the edge using the same short fade as the tab strip. Keep the wrench crisp and remove the overflow cue at the end.
- **Scrolling and focus.** Cancel key activation once a horizontal drag begins. Scroll a keyboard-focused key fully into view. Retain each row’s position while editing, switching tabs and temporarily showing tools or search. Start each row at its beginning on a fresh app launch.
- **Go to Line.** Use one numeric field in a single row. Open Bookmarks from the bookmark icon. Enter `214` to jump to the start of line 214 or `214:12` to specify column 12. Provide a colon shortcut beside the field for numeric keyboards. Keep the total line count visible and flag invalid input inline. Validate against the [position rules](#status-bar-and-pickers). Disable Go for invalid input and keep the cursor in place. Preview the highlighted destination for valid input without moving the editing caret. Go commits the jump. Cancel restores the original view and selection.

### Find and Replace

- **Find.** Keep one docked row with a leading Replace toggle, filter sliders, a query field containing the match count, previous and next arrows and Close. Prefill from a single-line selection. Show a clear button when populated. Keep queries in the current session only. When the controls cannot fit at full target sizes, use the [compact-window layout](#large-text-in-the-editor) even at normal font scale.
- **Filters.** Use a single sliders button in portrait and landscape, exclusively for search filters. Anchor a compact popup to it without dismissing the keyboard. Offer Match case, Whole word and Regular expression, plus Search within selection when text is selected. All start off. Tint the sliders lavender when filters are active. Keep the selected range as the scope while navigating matches.
- **Replace.** Use opposing horizontal arrows for the toggle. Label it **Show Replace** or **Hide Replace** for accessibility and highlight it while expanded. Disable it outside writable Edit. Tapping it shows or hides a second row with the replacement field, Replace and Replace all. Preserve both fields, filters and scope. Opening Replace directly starts expanded. Allow both fields to expand for multiline input. Enter advances and Shift+Enter goes back in compact Find. In expanded multiline input allow literal line breaks and use the arrows for navigation.
- **Matches.** Use muted amber for matches and brighter amber for the current one. Scroll the current match into view above the controls and keyboard. Briefly announce “Wrapped to beginning” or “Wrapped to end” when navigation cycles.

| Search state | Feedback |
| --- | --- |
| Empty | Show the Find hint without a count. |
| Pending | Delay the progress indicator to avoid flashing during fast searches. Disable actions on stale results. |
| Matches | Show “2 of 8”. Navigation covers up to 1,000 matches. Use “2 of 1,000+” only when more exist and explain the navigation limit. |
| No matches | Show “No matches” and disable navigation and replacement. |
| Invalid pattern | Explain the error inline without a count. Disable navigation and replacement. Provide brief regex and capture examples through Help. |

#### Expandable search results

Keep one Find interface for the current document. Start compact. No separate search page, permanent toolbar or additional setting is needed.

| State | Layout and interaction |
| --- | --- |
| Compact Find | Tap the match count with its upward chevron to hide the keyboard temporarily and open split view. |
| Split view | Show a scrollable results panel above the docked Find bar, initially around 40% of the screen. Keep the document and right-aligned status bar visible above it. Tap a result to reveal its match in the document and leave the list open. |
| Expanded list | Fill the editor area below the tabs with results and keep Find docked. Include nearby source text for context. Tap a result to reveal the match and return to split view. |

- **Results toggle.** Give the entire count and chevron one generous touch target, separate from clearing or editing the query. Point up to show results and down to hide them in either open state. Announce the count and available action. Disable the toggle when no current matches are available.
- **Controls.** Drag the handle or use the panel header’s expand and shrink controls to move between split and expanded results. Closing the panel returns to compact Find. Tapping the query restores compact Find and the keyboard. Back collapses expanded results to split view, then compact Find before closing search. The Find row’s × closes search directly. Preserve query, filters, scope and list scroll position across transitions.
- **Rows.** Show a muted right-aligned logical line number and a monospace snippet centered on the match. Group hits on the same line with a count. Keep the counter and arrows occurrence-based. Synchronize the active result, editor highlights and previous/next navigation. Mark the current row with a slim lavender indicator and its current match with brighter amber.
- **Actions.** Long-press for Copy matching line, Copy matched text, Select line or Bookmark line. Copy from the source, including text omitted from the snippet. Keep replacement actions in the docked controls.
- **Large files.** Render visible rows and request bounded snippets on demand. Avoid copying whole long lines to populate results. Keep scrolling responsive while results arrive. Explain when only the first 1,000 matches are available for navigation. Never use the number of grouped rows as the total match count.

#### Replacing safely

- Require writable Edit for every replacement. Keep Find available in View and read-only. Emphasize **Replace**, which changes the current match and advances. Support capture references such as `$1` in regex replacements. Label empty replacements **Delete** and **Delete all** so the effect is explicit.
- Before **Replace all** or **Delete all**, show a compact confirmation with the filename, entire file or selected range, exact affected count including matches beyond the navigation limit, and two or three representative before-and-after examples when available. If the preview covers only some matches, show the remaining count below it, for example **+ 6 more matches** after two examples out of eight. For selection scope identify the affected range in the confirmation and restrict examples to it. Count occurrences, including multiple matches on one line. Count and prepare off the UI thread. Offer Cancel and the explicit replacement or deletion action.
- Apply the batch as one undoable edit only if the active tab, document, revision, scope, query, replacement, options and edit permission still match. Cancel stale work and explain why. Refresh matches after edits. Leave saving to the user.
- **Timed Undo.** Show a compact message above the status bar with the actual count, for example “Replaced 8 matches” or “Deleted 1 match”, and **Undo**. A thin progress line counts down for five seconds, then the message disappears. Pause while the action has focus or is being touched and respect longer accessibility timeouts. Dismiss the shortcut if it would undo a different edit or affect another tab. Normal undo history remains available after the message expires.

### Native selection and clipboard

Keep Android’s floating selection menu. Selecting text leaves the regular extra keys available. When the keyboard is closed, selection alone leaves it closed.

- **Cursor only.** Long-press an empty writable draft to offer Paste when the clipboard contains text. Tapping the current caret or holding whitespace in a populated document offers Paste when available, Select line and Select all. Avoid empty menus.
- **Selected text.** Preserve Cut, Copy, Paste, Select all and Select line through the native menu and its overflow. Pasting inserts at the caret or replaces the selection. Keep keyboard shortcuts available.
- **View and read-only.** Keep selection and copying available. Hide editing tools and prevent mutations through every input path.

Use a muted lavender selection fill, legible text and lavender handles with generous touch targets. Provide a magnifier during precise dragging and autoscroll near the edges. Keep double-tap word selection, triple-tap line selection and gutter gestures. Replace the position readout with a compact character and logical-line count such as `38 chars · 2 lines`.

### Text tools

**Toggle quick tools with the fixed wrench.** With one regular row, show the icon-only tools above it. With two regular rows, temporarily replace the top row with tools. Keep the main row and keyboard available. In a constrained window with the upper row temporarily collapsed, restore it when space returns. Highlight the wrench while expanded. Tap again to restore the previous layout. Preserve the caret, selection and editing context.

| Control | Finalized behavior |
| --- | --- |
| Quick tools | Default order is Move up, Move down, Indent, Outdent, Duplicate and More. Allow customization of the first five in Settings. Keep More fixed at the end. Give each icon an accessible name and long-press tooltip. |
| More tools | Temporarily hide the keyboard and native popup. Keep the selection highlighted and show the affected line or range above a two-column grid. Pair every command with its icon and name, including the quick tools. Dismissal restores the prior keyboard and editing state. |
| Full command list | Include the five default quick commands plus Copy lines, Insert above, Insert below, Join lines, Toggle comment, Trim line ends, Change case, Sort lines, Remove duplicates, Tabs and spaces and Delete lines. Use singular labels where appropriate and muted red for destructive actions. |
| Advanced commands | Show choices and a preview where useful, such as sort order and case sensitivity. State the affected range before applying. Back returns to More tools. |

**Scope and safeguards**

- With no selection, line commands act on the entire logical line containing the caret, even when it wraps or the caret is mid-line. Join uses the next line. Never implicitly target the whole document.
- With a selection, use the [logical lines shown in the selection count](#status-bar-and-pickers). Move the block together, preserving order and selection. Duplicate copies the selected text, or the current line when nothing is selected.
- Keep the caret with its content when moving lines. Indent and Outdent change leading indentation using the configured tab width and spaces preference.
- Keep quick tools open across repeated actions. Disable invalid moves at document boundaries. Require multiple lines for sorting and removing duplicates. Offer Toggle comment only for supported syntax. Each modification is individually undoable.

### Editor surface and large-file navigation

- **Plain text.** Keep the writing surface uncluttered, with muted line numbers, a thin gutter divider and the existing current-line treatment. Indentation guides, visible whitespace and trailing-space highlighting are independently optional and off by default.
- **Wrapped text.** Number only the first visual row of each physical line. Keep ordinary prose unshaded. Offer subtle alternating graphite bands for heavily wrapped files such as CSV. Extend each band across all visual rows of one physical line, even when a quoted CSV record spans several lines. Offer faint continuation arrows as an alternative to bands. Neither treatment changes text or consumes additional text width.
- **Gutter.** Preserve tap to select a line, tap again to clear and drag to select multiple lines. Long-press a line number to toggle a bookmark. Show bookmarks in the gutter and as lavender marks on the scroll track. Show amber marks only for active search results.
- **Bookmarks.** Open the list from Go to Line. Include logical line numbers, bounded excerpts and accessible add/remove actions. Track each marked line as surrounding text moves, including block moves and undo. If the entire marked line is deleted, remove its mark and restore it on undo. Keep bookmarks with the tab through switching, rotation and private session recovery. Store them as metadata without editing the file or changing dirty state. Do not attach stale marks to unrelated content after a reload.
- **Matching brackets and zoom.** Subtly highlight a matching pair only beside the caret. During pinch zoom, show the current editor size and Reset briefly. Keep size adjustable in Appearance.
- **Scrolling.** Enable the edge scrubber for scrollable files. Default to the right edge with a left-side preference. Give the thin visual control a generous touch target that respects Android Back gestures. Show a horizontal position indicator when navigating long unwrapped lines.

| Interaction | Scrubber feedback |
| --- | --- |
| Ordinary scrolling | Show a thin neutral scrollbar and fade it after inactivity. |
| Grab and drag | Expand the handle in lavender. Follow the destination without moving the caret or changing the selection. Count physical lines independently of wrapping. |
| Fast drag | Show the destination line, total lines and percentage in a compact counter clear of the finger and target line. |
| Slow drag or brief hold | Expand the counter with a short excerpt of the target line. Use bounded reads so large files remain responsive. |
| Release | Dismiss the preview and settle at the destination. |

Keep the right-aligned status bar tied to the editing position or selection throughout. The temporary preview reports the reading position. Preserve header swiping and keyboard insets. After substantial scrubber, search, bookmark or Go to Line jumps, briefly offer a return to the previous reading position. Keep it local to the same document.

### Save dialogs, error feedback and recovery

**Closing and saving.** Use compact centered dialogs with a neutral surface, one filled theme-accent primary action and restrained coral text for destructive actions. Show the filename and parent folder when available. Android Back cancels the dialog. Keep ordinary save commands in the editor overflow.

| Situation | Decision |
| --- | --- |
| Unchanged document | Close immediately, including untouched empty drafts. Protect modified drafts even when their text has been deleted. |
| Modified writable file | Ask **Save changes?** Offer Discard, Cancel and **Save**. |
| Modified file with write access lost | Offer Discard, Cancel and **Save a copy**. Explain that the original cannot be updated. Do not offer Save or Overwrite. |
| Modified file whose source disappeared | Preserve the buffer and offer **Save as** to choose a location, Cancel or Discard. |
| Unsaved new draft | Ask **Save this draft?** Explain that the user chooses a name and location. Offer Discard, Cancel and **Save as**. |
| Save as | Use the Android file picker and preserve existing extensions. Canceling leaves the tab and edits intact, even during a close. |
| External change detected before overwrite | Show **File changed elsewhere** and explain that saving would replace the external changes. Offer **Save a copy** as primary, **Cancel** and a restrained destructive **Overwrite** only while writable. Keep Reload in overflow. |

#### Reload and Save a copy

- **External conflict.** To use the external version, cancel the prompt and choose **⋮ → Reload**. If the source changes again before overwrite, ask again. If access changes, follow the protected-file rules.
- **Reload and encoding reopen.** Offer Reload for existing sources, including when a clean file changed elsewhere. For modified writable files offer **Save and reopen**, **Discard and reopen** and **Cancel**. Protect against external changes before any overwrite. For modified protected files require saving a copy or an explicit discard decision before replacing text. Treat a successful copy as a separate destination and stop the original reload.
- **Load before discarding.** Discard and reopen authorizes swapping in a successfully loaded replacement. Keep the original buffer, edits, history and recovery data until the replacement is ready. On failure, cancellation, loss of access or an intervening edit, abandon the swap and retain the current tab. A successful preceding save remains valid. Explain a failed load and offer Retry.
- **Save a copy.** Use the system picker for a different writable destination. Preserve the original. On success continue in the same tab under the copy’s name and location, in Edit with undo history, caret and reading position intact. For a pending close, close only after a matching current save. If edits have advanced, keep them modified against the copy and keep the tab open. Never switch the destination on failure or picker cancellation. Do not overwrite another open tab’s unsaved work.
- **Missing or protected source.** Keep the buffer. Offer Save as in overflow for a missing file, or Save a copy after permission loss. Disable unavailable writes in all prompts and shortcuts.

#### Save feedback and recovery

**Tab feedback.** Keep the orange dot for unsaved changes. Show compact progress for slow writes without shifting the title. Replace the dot with a brief checkmark after a confirmed current save, then clear it. Skip routine success toasts. Apply the same rules to keyboard shortcuts. Only clear the modified state or complete a pending close if the successful write still matches the tab, document, revision and format. If newer edits exist, keep the dot and tab open and briefly say “Saved. Newer edits remain unsaved.”

**Messages.** Use a compact panel above the right-aligned status bar, or above the active keys or bottom inset when the bar is hidden. Keep the caret visible and the document usable. Keep ordinary Save as and Save a copy commands in overflow. Respect the existing conflict and close prompts. Reserve modal prompts for decisions that risk losing work.

| Event | Feedback |
| --- | --- |
| Save failed | Name the file and cause when known. Keep the tab open and modified, including during a pending close. Offer **Details** and **Retry** while retrying is possible. Dismissing the message preserves the edits. |
| Storage full | Explain that edits remain open. In Details, suggest freeing space before retrying or using **⋮ → Save as** to choose another location. |
| Write access lost | Show the lock and retain unsaved edits. Point directly to **⋮ → Save a copy** in the message. Offer **Details** and omit Retry while the destination is unwritable. |
| Private recovery failed | Keep an amber warning visible until recovery succeeds. Explain that edits since the last good snapshot could be lost if Texto closes. Show the snapshot time if known. Offer **Details** and **Retry** for the private snapshot only. Preserve the last good snapshot. |
| Draft restored | Briefly show “Draft restored · Unsaved” with the filename and recovery time if known. Details explains that the original is unchanged and, if the last snapshot failed, that later edits may be missing. |

**Recovery.** Restore available private drafts automatically after interruption, including tab order, active tab, mode where permitted, cursor and scroll position. Keep recovered changes marked unsaved. Show the last successful snapshot time in File info. Never overwrite the source during recovery or revive explicitly discarded edits.

### Markdown Reader — focused reader

Use a dedicated full-screen reading surface. Replace the current Close and conditional Edit actions with **one leading Back arrow**. Leaving Reader returns to the source without closing the tab or forcing Edit. This works the same for writable and protected files.

- **Entry.** Show **Read as Markdown** in overflow for eligible files in View, Edit and read-only. Hide the keyboard and render the current buffer, including unsaved changes, without saving or changing source mode.
- **Shortcuts.** For eligible writable files, hold the pencil in View or the eye in Edit to open Reader directly. A completed hold consumes the tap. On first use, briefly show “Hold for Reader” or the combined “Tap to edit · Hold for Reader” under the mode icon. Use system long-press feedback. Keep the lock dedicated to read-only details. Offer the book icon as an optional Markdown Reader key under Keyboard → Add keys → Actions. No additional header button or overlay is needed.
- **Header.** Match the editor bar height. Show Back, the filename with its modified dot when applicable, Contents, Find and Theme. Shorten long names in the middle. Hide Contents for documents without headings. Leave the full area below for reading, without a bottom toolbar, editor status row or extra keys.
- **Navigation.** Contents opens an indented heading outline with the current section highlighted. Tap a heading to jump. Find searches rendered text case-insensitively, with previous, next and a match count. Theme opens the same picker as Markdown Reader settings. Keep both entry points synchronized.
- **Return.** Dismiss an open panel or search first. From the page, the arrow and Android Back restore the original tab, mode, cursor, selection, scroll position and keyboard visibility where permitted. Remember reading position separately per tab while the revision is unchanged.
- **Typography.** Use adaptive side margins of about 20 dp on phones, system sans-serif body text, proportionally scaled headings and subtle quote rules. Keep links distinct and task checkboxes non-editable.
- **Code and diagrams.** Give code blocks a neutral rounded surface, a language label when known and a copy control. Use monospace for code. Scroll wide code horizontally by default. Tables and Mermaid diagrams always scroll independently. Support diagram zoom and keep errors local with expandable source.
- **Offline use.** Keep rendering and Mermaid offline. Open external links via the system browser. Explain the existing 5 MiB limit and keep the source accessible when rendering is unavailable.

### Settings — categories

Replace the long Display and Editing lists with a category index. Use a compact Back toolbar with Search on the index. Each category row has an outline icon, title, short summary of its contents or current values, and a trailing chevron.

| Category | Preferences and information |
| --- | --- |
| Appearance | Theme, font family, font size and a live sample using the editor palette, line numbers, syntax colors and current-line treatment. Update it immediately as preferences change. |
| Editor | Line numbers, status bar, word wrap, current-line highlight, whitespace, indentation, tab width and spaces. |
| Keyboard | Extra key visibility and order, optional second row, quick tools and hardware shortcut reference. |
| Tabs and navigation | Grid or list for open files, tab strip, edge scrubber visibility and side, and wrapped-line treatment. Preserve left and right header swipes. |
| Files and recovery | Opening mode, reading position, new document defaults, private drafts and recent history. |
| Markdown Reader | Live preview, independent theme, text size, line spacing and code wrapping. |
| Advanced | Fullscreen, keep screen on, Terminal CLI setup for Termux and ADB shell, and Tips and gestures. |
| About | App identity, version and build number, recovery information, GitHub, third-party licenses and developer credit. |

- Group related preferences on rounded graphite surfaces in dark mode with subtle neutral dividers. Reserve category icons for the index. Use small accent section labels, right-aligned muted values and lavender for active switches and selected choices.
- Make the whole row tappable for toggles. Apply changes immediately without a Save button. Word wrap and line numbers share the same preferences as the editor overflow and stay synchronized in both directions.
- Offer **Reset to defaults** in the overflow of each preference category. Confirm the category and scope before resetting. Cancel preserves the current choices. Never reset documents, recovery snapshots or history. About has no reset.

#### Settings search

- **Entry.** Tap Search on the Settings index to open a dedicated page. Reuse the rounded neutral field from file and tab search, with a leading Back arrow and the hint “Search settings”. Focus the field and open the keyboard. Show a filled circular clear button inside the field only while it contains text. Clearing keeps focus.
- **Empty query.** Show four fixed suggestions with their categories. Use Font size, Word wrap, Extra keys and Remember reading position. Keep the query only for the current search session. Store no search history.
- **Matching.** Update results locally as the user types. Rank exact preference names first, then partial names, keywords and category matches. Recognize synonyms such as night or black for Theme, zoom for Font size, resume for Remember reading position, spaces for indentation, Windows or CRLF for Line endings, Termux or ADB for Terminal CLI and physical keyboard for Hardware shortcuts. Route version and license to About. Match autosave and backup to Private drafts while explaining that only explicit saving updates the source.
- **Results.** Show the preference name, category and section path, current value where applicable and a chevron. Tapping a row only navigates. Hide the keyboard, open the destination, scroll the matching control into view and fade its soft lavender highlight over about 1.5 seconds.
- **Return.** Back from the destination restores the query and result scroll position with refreshed values. The search arrow returns to the Settings index at its previous position.
- **No matches.** Show “No settings found” and “Try another name or keyword.” Keep the field editable and omit artwork and extra actions.

#### Editor and keyboard preferences

Disable dependent controls when their parent setting is off and retain the user’s choices for when it is enabled again.

**Editor**

- Show a small live sample above the controls. Reflect wrapping, line numbers, highlighting, whitespace and indentation changes immediately.
- Group Line numbers, Word wrap, Highlight current line, Show whitespace, Highlight trailing spaces, Indent guides and Status bar under Display.
- Group Tab width and Use spaces under Indentation. Offer 2, 4 and 8 in a compact picker.

**Keyboard**

- **Layout.** Provide Extra keys and Second row switches. Follow the [editor row behavior and defaults](#editor-controls-with-the-keyboard-open). Turning off the upper row preserves its contents and order.
- **Preview.** Keep a live, scrollable preview visible during customization. Match the editor’s available width, key sizes, icons, spacing, edge fades and fixed wrench. Preserve layouts across theme changes and app updates. Give unfamiliar symbols long-press tooltips.
- **Key order.** Drag handles to reorder within or between rows. Tapping a key offers Move up, Move down and Move to other row where applicable. Minus hides a key and offers Undo.
- **Add keys.** Open a multi-select bottom sheet grouped into Modifiers, Editing, Navigation, Brackets, Symbols and Actions. Show a Top row / Main row selector only when both rows are enabled. Dim and check keys already present. Update the action count as keys are selected, for example **Add 2 keys**. Append keys in selection order to the chosen row.
- **Actions.** Offer Find, Replace, Go to line, Markdown Reader, Toggle word wrap, Toggle bookmark, Previous tab, Next tab and Tab manager as optional keys. Users can put them anywhere in either row. Disable unavailable commands, including Reader for unsupported files. Keep Save and Save as out of the key picker.
- **Quick tools.** Show a live icon strip above a named list. Drag the five customizable tools to reorder them. Tap a tool to replace it from an icon-and-name picker. Prevent duplicates. Show More locked at the end. Keep destructive commands such as Delete lines available only through More tools.
- **Hardware shortcuts.** Provide a searchable reference grouped into Files and tabs, Search and navigation, Selection, Editing and Clipboard. Pair each action with keycaps. Match either the action name or the combination, such as Go to line or `Ctrl+G`. Leave remapping for future consideration.
- **Reset scope.** Regular key order and quick tools each have independent **Reset to defaults** actions. Name the affected layout in the confirmation.

**Shortcut reference and selection behavior**

Include search terms such as “select word”, “end of file” and “next match”. The following is the target design. Only advertise bindings supported by the installed version.

| Move | Extend selection from the anchor | Distance |
| --- | --- | --- |
| ← / → | Shift+← / → | One visible character at a time, keeping emoji and combining sequences intact. |
| ↑ / ↓ | Shift+↑ / ↓ | One visual row, retaining the preferred horizontal position across wraps and short lines. |
| Ctrl+← / → | Ctrl+Shift+← / → | Previous or next word boundary. Retain Alt+← / → and its Shift variants as aliases. |
| Home / End | Shift+Home / End | Start or end of the logical line, excluding its newline. |
| Ctrl+Home / End | Ctrl+Shift+Home / End | Start or end of the entire document. |
| Page Up / Page Down | Shift+Page Up / Page Down | One visible page, accounting for the keyboard and editor bars. |

- **Compatibility.** Hardware Shift+arrows already extend selections. This design changes Ctrl+Left/Right from logical line boundaries to word boundaries. Home and End take over line jumps. Apply the same movement rules to extra keys and hardware keys using the [position rules](#status-bar-and-pickers). Keep the selection anchor fixed across repeated movements and direction changes. Scroll the moving end into view.
- **Selection and clipboard.** Ctrl+L selects the current logical line. Ctrl+A selects the whole document even with an existing selection. Ctrl+C copies, Ctrl+X cuts and Ctrl+V pastes. Escape dismisses the active panel first, then collapses a selection at its moving end. Respect focus in Find, Replace and other input fields.
- **Search and navigation.** Ctrl+F opens Find, Ctrl+H opens Replace and Ctrl+G opens Go to line. F3 and Shift+F3 step to the next and previous matches.
- **Editing.** Ctrl+Z undoes, Ctrl+Shift+Z or Ctrl+Y redoes. With a multiline selection, Tab indents and Shift+Tab outdents touched lines. With no selection, Tab follows indentation preferences and Shift+Tab outdents the current line. Ctrl+Backspace and Ctrl+Delete remove the preceding or following word, or just the selection when present. Make each command undoable. Require writable Edit for mutations.
- **Files and tabs.** Ctrl+T creates a draft, Ctrl+O opens a file, Ctrl+S requests Save and Ctrl+W closes the current tab with unsaved-change protection. Ctrl+Tab and Ctrl+Shift+Tab cycle forward and backward in tab order.

#### Tabs and navigation

| Preference | Choices and default |
| --- | --- |
| Open files layout | Show visual Grid and List tiles. Select List by default. |
| Show tab strip | On by default. When hidden, retain a minimal swipeable header with the filename, modified indicator, count, mode and overflow. Omit the neighboring tab. |
| Edge scrubber | On by default. Offer Right (default) and Left. |
| Wrapped lines | Default to Automatic, with plain prose and subtle alternating bands for heavily wrapped CSV. Also offer Plain, Alternating bands and Continuation arrows as explicit choices. |

#### Files and recovery

| Section | Setting | Default and behavior |
| --- | --- | --- |
| Opening | Open in View mode | Off. See [opening precedence](#view-edit-and-read-only-files). Explain that new external opens start in View and existing tabs retain their mode. |
| Opening | Remember reading position | On. When reopening a closed file, restore its cursor and horizontal and vertical reading position where possible. Use a logical text location to accommodate wrapping and font changes. Fall back to a valid location if the file changed. |
| New documents | Encoding | UTF-8. Choose from a selection sheet. |
| New documents | Line endings | LF. Choose from a compact anchored popup. Both defaults apply only to new documents. Preserve existing file formats. |
| Recovery | Private drafts | Automatic. Tap for an explanation of on-device recovery, restored tabs and unsaved changes. Point to File info for the last successful snapshot. Keep “Only Save writes to the original file” visible on the settings page. |
| Recent files | Remember recent files | On. Keep up to 20 entries. Switching off stops recording new history and positions. Existing history remains until explicitly cleared. |
| Recent files | Clear history | Show the entry count. Confirm removal and explain that source files, open tabs and private drafts are unaffected. Allow removing individual entries from their Recent files menus. |

- Store closed-file positions with their history entries. Removing an entry also removes its position. Clearing history clears all such positions. Turning off position memory skips recording and restoring closed-file positions. Keep live tab state and interruption recovery independent of these preferences.
- If automatic recovery fails, replace Automatic with amber **Needs attention**. Link to the [private recovery warning and Retry](#save-feedback-and-recovery). Omit interval, disable and bulk draft deletion controls.

#### Markdown Reader

Show a live rendered sample at the top with a heading, paragraph, link and blockquote. Update it immediately using the chosen Reader appearance. Keep the surrounding Settings screen in the app theme.

| Section | Preference | Choices and default |
| --- | --- | --- |
| Reading | Theme | Default to Follow editor. Also offer Light, Dark and AMOLED with a true black background. Use a bottom sheet with an Aa swatch for each theme and a checkmark on the active choice. |
| Reading | Text size | Default to 17 sp. Use minus and plus controls from 12 to 28 sp, independent of the editor font size. |
| Reading | Line spacing | Compact (1.4), Comfortable (1.6, default) or Relaxed (1.8). |
| Code blocks | Wrap long lines | Off by default. Wrap visually when enabled. Copy always preserves the original code and line breaks. Keep the language label and copy control visible. |

Apply changes immediately to the Reader alone. Preserve the reading location through text reflow and theme changes. Offer **Reset to defaults** in the category overflow menu to reset just these four preferences.

#### Advanced

| Section | Control | Default and behavior |
| --- | --- | --- |
| Display | Fullscreen | Off. Hide Android system bars. An edge swipe reveals them temporarily. Preserve the editor header, status bar, extra keys and keyboard behavior. |
| Display | Keep screen on | Off. Prevent screen timeout while editing or reading in the foreground. Mention increased battery use below the switch. |
| Integration | Terminal CLI | Open a dedicated setup page for Termux and ADB shell. |

**Tips and gestures**

Offer a short, searchable **Tips and gestures** guide under Settings → Advanced, keeping the eight-category index and minimal About page. Include it in Settings search. Group examples by task, including header swipes, holding a line number to bookmark, holding the pencil or eye for Markdown Reader, locking modifiers and copying version information. Keep it available offline and entirely voluntary. Skip onboarding, new badges and duplicate menu commands. Essential operations remain accessible without discovering a gesture.

**Terminal CLI**

- Replace the combined dialog with a two-option selector. Start with Termux and remember the last environment selected. Keep instructions, scripts, examples and help available offline.
- Show numbered steps and a copyable launcher location for the selected environment. For Termux, review and copy the script, paste it into Termux, press Enter and run `texto`. Show the usual location `$PREFIX/bin/texto`. For ADB, start `adb shell` on the computer before pasting into the device shell. Explain that the alias lasts for that session. Show the full launcher path for future shells, normally `/data/local/tmp/texto`. Account for alternate install paths chosen by the script.
- **View script** opens a full-height sheet with read-only, horizontally scrollable monospace text, the destination and an explanation of what the script creates or replaces. Offer **Copy setup script** on both surfaces. Confirm copying with a brief **Copied ✓** state. Execution stays with the user. Only show installation status if it can be verified.
- Provide individual copy buttons for `texto` (launch), `texto notes.txt` (open or create), `texto .` (open supported files in the current directory), `texto a.txt b.txt` (multiple files) and `texto "My Notes.txt"` (spaces in a name).
- Include update and removal instructions and expandable troubleshooting for missing commands, permission errors and inaccessible files. Explain Termux-private storage and shared Android storage.

#### About

Use a flat, single-column page with a Back arrow and **About** title. Leave out overflow, reset, section cards and dividers.

- Center the circular lavender app icon and **Texto** above a muted version line. Combine the installed version and build number, for example **Version 1.0.0 (1)**. Show a Beta badge only on prerelease builds. Long-press the version to copy both values. Provide an accessible copy action. Omit a visible copy icon, chevron and separate build sheet.
- Left-align **Offline text editor for Android** followed by “Write notes, edit code and read Markdown, from quick drafts to large files.”
- Pair a small lavender lock with “Texto keeps private recovery drafts. Your original file changes only when you save.”
- Use two unboxed rows with leading icons. **View on GitHub** opens the project repository externally. **Third-party licenses** opens the searchable, offline list of library notices. Leave issue reporting to the repository.
- Center the muted italic credit *Created by kalaLokia* near the bottom. Allow the page to scroll on short screens and at larger text sizes.

## Adaptive behavior and verification

### Accessible controls and limited space

- In constrained windows prioritize document, caret and moving selection end, then active editing or search controls, essential header, position, extra keys and formats, then secondary previews and neighboring titles. Temporarily collapse the optional upper key row if needed and restore it when space returns. Preserve its configuration.
- Apply the [timed Undo](#replacing-safely) focus, touch and accessibility timeout rules to other temporary actions. Keep persistent errors available. Reposition supporting controls around Android’s selection menu when possible.

### Large text in the editor

Adapt to measured space after Android applies font and display scaling. Use 150% and 200% as review cases. Keep editor text size independent of interface scaling.

| Area | When space runs short |
| --- | --- |
| Joined tabs | Keep a single row. Reserve the fixed controls first, shorten the active name in the middle and retain the unlabeled neighbor edge for multiple tabs. Grow height only enough to avoid clipping. |
| Status | Follow the [compact status rules](#status-bar-and-pickers). Drop the optional shortcut first and use compact coordinates such as `214:12` with an accessible line and column label when necessary. |
| Extra keys | Show fewer complete keys as labels grow. Keep the [scrollable layout](#editor-controls-with-the-keyboard-open) and never add a third row. |
| Find and Replace | Keep the query and match counter together. When the query would become unusably narrow, move navigation and filter controls to a temporary second line. Keep the Replace toggle, results and Close reachable. Let replacement actions wrap below their field as needed. |
| Results and prompts | Prefer the expanded list if split view cannot show useful document context. Wrap explanatory text, stack actions and allow long dialog content to scroll with decisions reachable. |

### Verification before implementation sign-off

Check compact phones at 100%, 150% and 200% font scales with a long modified filename, Mixed endings, a selection and the keyboard both open and closed. Check TalkBack editing and recovery, keyboard-only navigation, reduced motion and all three palettes. Exercise landscape Find with the keyboard open, split-screen resizing, floating keyboards, two-row keys and rotation during dialogs. Check emoji, combining marks, Hindi, Malayalam and right-to-left text. Include a wrapped CSV, a 100 MB log, long unwrapped lines, similar modified filenames, a read-only external file, Markdown and interrupted saves. See the [verification guide](verification.md). These are planned checks.

### Gallery consistency checklist

- Keep filenames, contents, counts, line endings and modified state consistent across related examples. Change only the property being demonstrated when comparing themes or font scales.
- Use the same Markdown source in the editor, Find, Reader and File info. The gallery’s `Orchid.md` example ends with a newline, so it has 28 logical lines. The eight matches for `trail` include two in the selection spanning lines 4–6.
- Label custom layouts and use the [default key order](#editor-controls-with-the-keyboard-open) elsewhere. Include restricted, failed and empty states alongside successful paths.
- Treat static mockups as visual references. Verify interactions, touch targets and Android scaling on devices.

## Deferred options

| Area | Revisit later |
| --- | --- |
| Gestures | An additional panel showing the full filename, folder and position during a swipe remains optional. The inline tab movement is finalized. Optional precision scrubbing by moving inward to lower sensitivity. Evaluate both after ordinary navigation is tested. Left and right tab swipes remain required. |
| Editor | Relative numbers, gutter density, column ruler, line spacing, margins, ligatures, additional fonts, end-of-line markers, occurrence highlighting, relative or percentage jumps and configurable scroll context. |
| Keyboard and tools | Presets, hardware shortcut remapping, key height, accelerating repeat, cursor pad, keyboard dismissal key, paragraph or bracket selection and additional line transformations. |
| Files and search | Modified-only filtering, rename, duplicate, share, print, focus mode, first and last line actions, more navigable matches, cross-tab search, log filtering and follow-end. |
| Appearance and Reader | Custom accents and syntax palettes, dynamic colors, dedicated high-contrast theme, preference transfer, Reader progress, heading-to-source jumps, custom fonts, margins and extra themes. |

**Outside this redesign.** Exclude permanent sidebars, a project explorer, phone split editing, continuous split Markdown preview, decorative gradients, heavy blur, glow, persistent icons for every option, separate density and motion settings, always-running analytics and automatic overwrites of source files.
