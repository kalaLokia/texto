# Using Texto

Open **Settings → Advanced → Tips and gestures** for offline help. Save explicitly to update the original file. Recovery restores the last successfully stored private draft.

## Upgrading from the public beta

Save important changes and back up your files before updating. Use the [installation checks](releasing.md#install-or-update-a-github-apk) and install over the existing app. If Android refuses the update, check the signing certificate and build number before doing anything else. Uninstalling deletes private drafts.

In **Settings → About**, the public beta shows 0.1.0 (4) and a Beta badge. Stable Aspen shows 1.0.0 (5). Check your open tabs and recovered edits before saving. If you see a recovery warning, use the recovery controls in **Settings** and save a separate copy of any visible edits.

## Phone-First Interface
- **Dual View / Edit Modes:** Quick one-tap toggle between viewing (read-only posture with no virtual keyboard) and editing.
- **Intelligent Mode Defaulting:** Files opened from external sources (File Manager, Share sheet, or `texto` CLI) default to **View Mode** to prevent accidental keyboard popups, while files created or opened within the app default to **Edit Mode**.
- **Read-only files** show a lock. Tap it for details and guidance on saving a copy.
- **Tabs** keep their own mode, selection and reading position. Swipe the joined strip or tap the count to manage tabs, reorder files and browse recent documents.
- **Navigation** includes a position indicator, an optional edge scrubber and a temporary Return action after large jumps. Hold a line number to toggle a bookmark.
- **Settings** has eight searchable categories and a two-pane layout on wide displays. Preview Appearance and Reader changes independently. Each preference category can be reset separately.

## Extra keys and line tools
- Customize the main row, optional second row and quick tools under Keyboard. Move tools between Active and Inactive and drag to reorder. The wrench stays in reach while the keys scroll and hides when no tools are active.
- Hold an arrow, page key or Del to repeat. Hold a paired symbol to insert its counterpart, such as `(` for `)`. Change case previews uppercase, lowercase, Title Case, camelCase and snake_case for the current line or selected lines.
- Tap Ctrl, Alt or Shift for one key, double-tap to lock and tap again to release. Combine Shift with movement to extend a selection.

### Typing assistance
All typing options under **Settings → Editor** start off.

- **Typing assistance** — Smart Tab advances to the next tab stop when using spaces. Smart Backspace removes leading indentation to the preceding stop, including mixed tabs and spaces. Auto indent carries indentation onto the next line and indents inside brackets, including manually typed pairs. Outdent empty lines on Enter steps back through previous indentation levels.
- **Lists and continuation** — Continue bullets and numbered lists repeats markers, increments numbers and resets Markdown checkboxes. Smart list nesting includes continuation. Tab nests the current list item and Shift+Tab moves it up. Enter or Backspace on an empty item returns to its parent style and numbering, then exits at the root. A blank line ends the lookup. Shift+Enter inserts a plain newline unless alignment is enabled, in which case text starts under the item content.
- **Brackets and quotes** — Auto-close places the cursor inside a pair. Type its closer to move past it. Optional controls delete empty generated pairs together, surround selected text and align a closing bracket with its opener when typed on an indented line.

## Find, Replace & Go to Line
- Tap **Aa**, underlined **ab** or `.*` for Match case, Whole word or Regular expression. Hold a button to see its name. Search within selection appears when Find opens with selected text.
- Use literal or regular expression search, case and whole-word filters, multiline queries and a fixed selection scope. Tap **Show results** beside the navigation arrows to see matches grouped by line alongside the document.
- Find navigates up to 1,000 matches. Replace All prepares the full set, including matches beyond the display limit. Review the count, scope and examples before confirming. Undo reverts the change in one step.
- Tap the cursor position to preview a line or `line:column` and browse bookmarks.

## Syntax Highlighting & Themes
- Built-in lightweight, line-based lexers for common formats:
  - JSON, Markdown, XML/HTML, YAML/INI, Shell scripts, Python, JavaScript, Kotlin/Java, C/C++
- The editor draws text immediately. A background worker fills in colors for visible lines and nearby rows.
- Themes: **Light**, **Dark**, **AMOLED Black**, and **Follow System**.

## Mobile Markdown Reader (with Offline Mermaid)
- **Full-Screen Reader:** Read `.md` and `.markdown` documents in an elegant, mobile-optimized typography layout.
- Hold the mode icon on writable Markdown or choose **Read as Markdown** from the menu, including for read-only files. Reader uses the current text, including unsaved edits, up to 5 MiB.
- Browse headings in Contents and search the rendered text. Follow the editor theme or set a separate theme, text size, line spacing and code wrapping.
- Copy labeled code blocks and zoom diagrams. Mermaid renders offline. Use standard flowcharts. The optional ELK layout is unavailable. A failed diagram shows a local error with expandable source.
- Close Reader or use Back to return to the previous editor mode and selection. A recent diagram page can be reused for 15 seconds when the document and reading preferences still match.

## Encoding & Line Endings
- Encoding detection and conversion for **UTF-8**, **UTF-16 LE**, **UTF-16 BE**, and **Windows-1252**.
- Reopen with a selected encoding or convert the working document. Only an explicit save updates the source.
- Preserve mixed endings or explicitly normalize to **LF** (Unix/macOS), **CRLF** (Windows), and **CR** (Classic Mac).

## Terminal Integration (`texto` CLI)

Open **Settings → Advanced → Terminal CLI**. Choose Termux or ADB shell, tap **View script** and review the launcher and destination. **Copy setup script** copies plain text. Texto never runs the script or checks installation status.

- **Termux** — Paste into Termux and press Enter. The launcher normally goes to `$PREFIX/bin/texto`. If the bin directory is missing, use the printed `$PREFIX/texto` path. For private files, choose Texto when prompted. Use a shared folder such as Download for directories.
- **ADB shell** — On your computer, enter `adb shell` first. Paste into the device shell and press Enter. The `texto` alias lasts for that session. Use `/data/local/tmp/texto` in future shells.

| Command | Action |
|---------|--------|
| `texto` | Launch Texto |
| `texto notes.txt` | Open or create a file |
| `texto .` | Open up to ten supported files in the current directory |
| `texto a.txt b.txt` | Open multiple files |
| `texto "My Notes.txt"` | Open a filename containing spaces |

Review and paste the new script to update the launcher. To remove it, delete only the launcher at the printed path and close the shell. **Show troubleshooting** covers missing commands, permissions and shared storage. **Settings → Advanced → Tips and gestures** also works offline.

---

## Keyboard Shortcuts (Hardware Keyboard)

| Action | Shortcut |
|--------|----------|
| **Find** | `Ctrl + F` |
| **Replace** | `Ctrl + H` |
| **Go to Line** | `Ctrl + G` |
| **Select Line** | `Ctrl + L` |
| **Open** | `Ctrl + O` |
| **Save / Save as** | `Ctrl + S` / `Ctrl + Shift + S` |
| **New Tab** | `Ctrl + T` |
| **Close Tab** | `Ctrl + W` |
| **Next / Previous Tab** | `Ctrl + Tab` / `Ctrl + Shift + Tab` |
| **Next / Previous Match** | `F3` / `Shift + F3` |
| **Undo / Redo** | `Ctrl + Z` / `Ctrl + Shift + Z` or `Ctrl + Y` |
| **Move by word** | `Ctrl` or `Alt` with `←` or `→` |
| **Extend selection** | `Shift` with a movement key |
| **Indent / Outdent** | `Tab` / `Shift + Tab` |

Search hardware shortcuts under **Settings → Keyboard** by action or key combination.
