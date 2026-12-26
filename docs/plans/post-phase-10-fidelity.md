# Texto after Phase 10 · Fidelity and verification plan

## 1. Scope

Baseline `codex/redesign-phase-10-settings` at `1c1ee4c`. Planning only. Cover all 15 ⚠️ and six ❌ findings in the [review](/Users/kalalokia/.codex/visualizations/2026/12/21/01a299ad-9ffc-76c2-8c79-4efeada4990d/Texto%20design%20fidelity%20review.md). Numbers refer to sections of the [final gallery](/Users/kalalokia/.codex/visualizations/2026/12/17/01a28543-ac5a-7b43-b60a-da516074388d/Texto-design-gallery.html). Both inputs are local. The [phase plan](../ui-redesign-implementation-plan.md) and [design notes](../ui-redesign.md) were present as untracked files at planning time.

**Start with Task 0, then W13 → F8 → F6.** Keep High fixes independently reviewable. Schedule the remaining work by priority and file ownership. The last batch collects outstanding release evidence. It authorizes measurement only.

Checked the Phase 1–10 history from `1fb0aa5` through HEAD, source TODO/FIXME markers, phase plans, [baseline](../ui-redesign-baseline.md), [Reader measurements](../reader-performance.md), [Phase 10 report](../phase-10-verification.md) and [verification guide](../verification.md). The release report predates the last save/history fixes. Its measurements are leads to recheck, not results for HEAD. No additional actionable code TODOs found. Phase 2/6/9 measurement follow-ups roll into V below. The original gallery is now available. API 26 compatibility fixes, stale Reader cleanup, bounded regex retries and the last save/history changes already landed.

Leave ✅ and 🔄 behavior intact. Exclude deferred options, new settings, redesigns, an extra Recents Clear All, alias guessing, new Find toggles, removing syntax extensions or copy tips, rebuilding Quick tools and speculative fullscreen fixes. Preserve explicit saves, private recovery, read-only guards, revision checks, undo, offline operation and input ownership. See §3 for the disposable emulator results.

## 2. Decisions needed

Dated entries record the agreed scope. Other entries remain recommendations.

| Decision | Recommended default |
|---|---|
| F8 · MIME vs filename | **Approved 2026-12-22** — Use `application/octet-stream` for the Create Document picker for both proposed and user-entered names. Keep the existing proposed-name logic and plain-text control. Require exact names and bytes without a provider-side rename. |
| W10 · numbering | **Approved 2026-12-22** — Use Untitled 1 for startup and repeated sole blank closes. Allocate the lowest free positive number across open and restored titles, including on last-tab replacement. Preserve existing titles and ignore the recovery placeholder. Treat post-restore collisions as Medium priority. If draft reopening is ever added, keep the original title even if its number has been reused. |
| W9 + W15 · opaque locations | Prefer the shortest distinguishing known parent, then a verified provider label. When still ambiguous retain the existing full identifier in expanded details/copy. Accept identical summaries where no reliable distinction exists. Never infer the sender or a filesystem path. |
| F6 · warning scope | Show the active document’s private recovery state, matching the existing editor warning and its Details/Retry target. No global all-clear claim or bulk retry. |
| A3 · optional count | Include it automatically only at spare width per the design notes. No preference or duplicate dirty dot. |
| S15 · size increments | Step through the existing 10, 12, 14, 16, 18, 20, 24 sp choices. Preserve current stored values until the user acts. |
| T1 · visual differences | **Approved 2026-12-22** — Limit corrections to the manager’s separate Dark (`#403651`) and AMOLED (`#35294A`) selected-fill tokens and count/clock artwork. Retain 48 dp targets, Light fill, current adaptive status behavior and Android text scaling. Keep platform chrome unchanged. |
| Release exceptions | Keep sign-off pending until V reports measurements and coverage. Require an explicit decision per remaining budget miss, slow legacy Reader case or unavailable release check. No blanket waiver. |

## 3. Task 0 · short verification before implementation

Use the unchanged baseline, synthetic content and a disposable API 37 Downloads picker. Save evidence outside the source tree. These checks are independent except for shared device state. Do not start visual corrections until 0b is complete.

| ID / source | Work and gallery | Likely files to inspect | Acceptance and test record | Depends on · size · risk |
|---|---|---|---|---|
| 0a · F8 | Save a nonempty draft as `Orchid-fidelity.md` and Save As an existing Markdown file as `Orchid copy.md`. Compare 56 Copy saved · same tab. | MainActivity, SaveCoordinator, FileOperationsTest | Use a heading, emoji and known newlines. Record title before launch, MIME, picker text, returned display name, actual Downloads name, byte comparison, reopened Reader and original bytes. Compare known-title and typed-title cases with a plain .txt control. Decide MIME vs proposed-name handling from where the suffix first changes. If a contract trial is needed, gate F8 on its result before shipping. | Stock picker · S · high, empty-draft evidence alone is insufficient |
| 0b · T1 | Capture Light, Dark and AMOLED at default, 150% and 200% system font scale. Compare manager, keyboard open, overflow and Settings to 58–61, then scaled editor, selection, list/status and search to 48–50 and 54. | EditorTheme, TabPage, JoinedTabStrip, SettingsActivity, activity_main.xml | Pair screenshots at matched width, density, content and IME state. Use theme frames for color and scale frames for geometry where combinations are absent. Record bounds, clipping, fills, contrast, count/clock ink and hit areas. Separate system chrome. Produce an evidenced correction list or close T1 with no changes. Restore scale. | Gallery + AVD · M · medium, mismatched fixtures |
| 0c · W10 + blank-close report | Trace cold start, close sole untouched draft twice, New twice, close a gap, restore and New against 07 New draft and 56 Blank draft. | MainActivity, TabManager, TabManagerInstrumentedTest | Record current and approved title sequences, including restored names and last saved tab closing. Turn into W10 cases. Preserve prompt, focus and recovery order. | Numbering decision · S · medium, duplicate titles |
| 0d · fullscreen hint | Only if already set up, enable 43 Advanced, wait 10 seconds and try overflow, editing and swipe reveal with IME closed/open on the AVD or available test hardware. | MainActivity, EditorSettingsInstrumentedTest | Log device, delay and response or mark skipped. Prior four-second check passed. Capture a repeatable failure before opening separate work. No implementation scheduled. | Cheap access only · S · low, device variability |
| 0e · F8 contract trial | On API 37 launch the system Create Document picker with `text/markdown`, `application/octet-stream`, `*/*` and `text/plain`. Compare a proposed .md title with replacing a .txt suggestion by typing .md. Include an available non-stock provider. | Standalone picker probe outside Texto, MainActivity and SaveCoordinator for comparison only | Record proposed and entered titles, returned display name, stored name and byte readback for each case. Compare to 0a and frame 56. No app changes. | 0a · S · high, provider-dependent suffixes |

### Task 0 results

22 December 2026 · [Baseline, confirmed ADB serials and APK digest](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/baseline.txt). Both runs used disposable AVDs with temporary state and the same debug APK at `1c1ee4c`. The [API 37 report](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/report.md) covers 0a, 0c and 0d. The [API 35 report](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/visual/report.md) covers 0b. All evidence is local and outside the repository.

| Check | Conclusion and evidence |
|---|---|
| 0a · F8 | **Confirmed.** On API 37 Downloads, the [draft](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/draftEntry.png) and [existing Markdown copy](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/knownEntry.png) both showed the intended .md name before Save. With `text/plain`, the returned names and disk entries were `Orchid-fidelity.md.txt` and `Orchid copy.md.txt`. Both stayed in the same tab and lacked Reader after reopening. `Plain.txt` stayed intact. [All outputs and the original matched the 25-byte heading, emoji and newline fixture](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/files-after.log). The suffix changed during picker creation. See 0e for alternative MIME results. |
| 0b · T1 | **Confirmed on API 35.** [Paired captures](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/visual/pairs.html) and [measurements](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/visual/measurements.txt) cover Light, Dark and AMOLED at 100%, 150% and 200%. Both manager targets measure 48 dp, but the count outline spans 126 px against 61 px of clock ink. Dark and AMOLED use `#392F4B` where frame 58 uses `#403651` and `#35294A` respectively. Light matches. At 360 dp, syntax shortens at 150% selection and Format appears at 200%. Document glyphs grow with system scale at a fixed editor preference. No loss of format access established. [Selection toolbar overlap](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/visual/selection-transfer.png) also reproduced on API 35 under W13. |
| 0c · W10 | **Confirmed.** Startup and two sole blank closes gave Untitled → Untitled 1 → Untitled 2. New twice added 3 and 4. Closing 3 and restoring preserved [2 and 4 in order](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/restoreTabs.png), with 2 active. New twice then yielded 1 and [a duplicate 2](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/collision.png). Closing the last saved file separately produced [Untitled 1](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/lastSaved.png). The collision affects draft identification. No text loss observed. |
| 0d · fullscreen | **Not reproduced.** After [separate 10-second waits](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/flows/fullscreen.log) in API 37 portrait with IME open and closed, overflow, transient system-bar reveal and editing worked. Keep fullscreen out of implementation. Hardware remains untested. |

**Deliberate keeps from 0b (API 35) · 2026-12-22**

- 🔄 Preserve Android document scaling at 150–200% with a separately adjustable editor preference. No implementation work.
- 🔄 Preserve current status-bar compaction, including abbreviated syntax and the Format fallback. No implementation work.

**W10 · Approved 2026-12-22.** A future reopened draft keeps its original title even if that creates a duplicate. Reopen last closed currently accepts only clean, file-backed tabs. Adding draft reopening remains outside scope.

### Task 0e results · API 37 Downloads

[Per-case picker report and screenshots](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/picker/report.md) · [Returned URIs and byte checks](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/picker/exact/matrix.log) · [Downloads hashes](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/picker/hashes.log). A standalone activity reproduced the AndroidX CreateDocument intent and received the write grant. Each typed case replaced `Untitled.txt`. Names below are returned display names, also confirmed on disk.

| Launch MIME | Proposed .md → returned | Typed .md → returned | Proposed .txt → returned |
|---|---|---|---|
| `text/markdown` | Exact0e1.md → unchanged | Exact0e2.md → unchanged | Plain0e9.txt → Plain0e9.txt.md |
| `application/octet-stream` | Exact0e3.md → unchanged | Exact0e4.md → unchanged | Plain0e10.txt → unchanged |
| `*/*` | Exact0e5.md → unchanged | Exact0e6.md → unchanged | Plain0e11.txt → unchanged |
| `text/plain` | Exact0e7.md → Exact0e7.md.txt | Exact0e8.md → Exact0e8.md.txt | Plain0e12.txt → unchanged |

**Confirmed.** All 12 readbacks and eight additional Markdown trials with CATEGORY_OPENABLE matched the original 25 UTF-8 bytes. Both generic types preserved .md and .txt and returned the corresponding MIME. **Approved 2026-12-22** — use `application/octet-stream` for editable names in F8. It tied with `*/*`. Keep the title logic and repeat 0a in Texto before shipping. Drive was installed without an account and exposed no selectable root. Non-stock providers and extensionless names remain unverified.

### Draft cleanup results · API 35 debug · 2026-12-22

**Closed tabs did not accumulate private recovery files in this run.** On disposable Texto35 (`emulator-5556`), each settled close removed the old tab’s manifest and payload within one second. Closing the last tab created a new blank tab with its own pair. [Report and device evidence](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/report.md) · [Per-action file additions, removals and before/after listings](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/deltas.md) · [Sample times](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/times.log).

Each sample used `adb -s emulator-5556 shell 'run-as xyz.kalalokia.texto find . -type f -exec ls -l {} \;'`. Sizes are logical bytes. A pair is one .meta manifest and its .draft payload. The first sample after a tap can precede app handling. [DraftStore.deleteDraft](../../app/src/main/java/xyz/kalalokia/texto/data/DraftStore.kt#L360) removes the manifest synchronously on success and queues payload and warning deletion on the writer. [Startup cleanup](../../app/src/main/java/xyz/kalalokia/texto/data/DraftStore.kt#L151) sweeps interrupted writes and unreferenced payloads when the manifest state can be determined.

| Action | Private file changes and timing |
|---|---|
| Dirty draft → Discard | First sample still showed the 3-byte payload and manifest. By 1 s both were gone and a new blank pair existed. |
| Close blank | Old pair gone in first sample. New blank pair by 1 s. |
| Save then close | By 2 s Save replaced the payload with a new 8-byte file, updated the manifest and added recent-files XML. Close removed the saved pair by first sample. New blank pair by 1 s, history retained. |
| Batch close | Discarding two dirty tabs removed the 5-byte pair by 0.6 s and the 4-byte pair by the first sample after its confirmation. New blank pair by 1 s. |
| Close → Reopen last closed → close | Reopening the saved source replaced the blank pair with a distinct 8-byte-content pair by 1 s. Second close removed it by first sample. New blank pair by 1 s. |
| Wait past Undo and restart | No additions or removals during the extra 8 s, force-stop or relaunch. Four files, 897 bytes. Cleanup did not wait for Undo expiry. |
| Clear history | By 1 s the recent-files XML shrank from 398 to 65 bytes. No files added or removed. Open blank pair unchanged. |
| Failed private save → Retry | Making the draft directory unwritable preserved the last good 4-byte payload and manifest. No marker could be added. Restoring access and retrying replaced the payload with 10 bytes and updated the manifest by first sample. Discard removed that pair by 1 s. |

**Retention cap.** [Reopen last closed](../../app/src/main/java/xyz/kalalokia/texto/ui/TabPage.kt#L318) holds one in-memory URI, tab index and pin state for a [clean saved tab](../../app/src/main/java/xyz/kalalokia/texto/ui/MainActivity.kt#L1180). Discarded drafts are ineligible. Temporary batch Undo can reference multiple saved files. Neither retains recovery text. [Recents](../../app/src/main/java/xyz/kalalokia/texto/data/RecentFilesStore.kt#L109) has a separate 20-entry cap.

**20 type → close → Discard cycles.** [Before](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/lists/cycle01before.txt) 4 files / 564 bytes → [after](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/lists/cycle20after.txt) 4 / 565 → [cold restart](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/lists/finalSettled.txt) 4 / 565. Each 7-byte edit returned to one fresh blank pair. Only the manifest grew by one byte as Untitled 3 became Untitled 23. **Unmatched snapshots after restart — none.** [Inventory](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/inventory.txt), [open tabs](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/finalManager.png) and [empty Recents](/Users/kalalokia/.codex/visualizations/2026/12/22/01a29bdc-2436-7c51-ae7b-5aea5bbfcfe4/cleanup/finalRecent.png) agree on one live blank and no stray payloads, parts or warnings. No H3 cleanup task warranted. These results do not establish a hard byte limit for open documents or cover failed deletions, unreadable manifests or prolonged writer backlog.

## 4. Batches and tasks

Each batch is a fresh session. Read its rows, dependencies and §6. Kotlin names default to `ui/*.kt` under the package root, XML to `res/layout`. Tests name existing suites to extend or rerun. S is a localized change, M spans several paths, L needs a device matrix or extensive measurement. Risk includes the failure to guard against.

### H1 · Workspace and tab manager · High

**W13 · review W13 and selection report · M · high risk of losing selection.** In `MainActivity.showTabSwitcher` and `showFindBar` end the editor’s floating action mode on transfer using `editor/EditorView.hideSelectionActionMode`. Both entries currently omit it. Find captures the range and query, so preserve the selection itself. Match 12 Selected text → 03 Open list/Recent files and 22 Compact Find. Extend TabPageTest and EditorSearchInstrumentedTest with a backward selection across emoji, caret menu, direct Find and manager → Recents. Assert no stale toolbar, correct query and frozen scope, no mutation, and usable selection after Back. Depends on Task 0 baseline. **Gate H1** with the review’s “trail trail Orchid” reproduction and §6.

### H2 · Files and recovery · High

**F8 · review F8 and picker report · M · high risk of wrong destination or extension.** `SaveCoordinator.request` already preserves suffixes and adds .txt when absent. `MainActivity` registers fixed `CreateDocument("text/plain")` and checks Reader eligibility by title. Switch to `CreateDocument("application/octet-stream")` for editable names as verified in 0e. Keep the existing proposed-title logic because the user can change the extension after launch. Match 56 Copy saved · same tab and 29 Unsaved draft. Extend FileOperationsTest and ProviderIoTest for proposed title/MIME, cancellation, failed creation, protected copy and intervening edits. Require exact requested .md name, byte round trip and Reader on reopen for both 0a cases, unchanged original, same tab, undo and correct dirty state. Report any unresolved picker case explicitly. Depends on 0a, 0e and H1 integration. **Gate H2** by repeating 0a plus §6.

### H3 · Files and recovery in Settings · High

**F6 · review F6, Phase 2 feedback and Phase 10 Files · M · high risk of misleading recovery status.** `SettingsActivity` currently shows static draft copy. `data/DraftStore` exposes per-ID recovery state and observers. `FileFeedback` already renders failure and private Retry. Connect the agreed tab identity from `MainActivity` to Settings and reuse that state and detail path. Match 32 Settings · warning and 42 Private drafts. Show Automatic normally, amber Needs attention on failure and reachable Details with the last good time when known. Keep the warning through recreation and failed retries, clear on successful publication, ignore unrelated tab events and detach observers. Extend DraftPersistenceInstrumentedTest and EditorSettingsInstrumentedTest with failed publication, no previous snapshot, tab switch and retry. Assert unchanged source, dirty state and last good recovery. Depends on F6 scope and H2 integration. **Gate H3** with injected failure and restored access plus §6.

### M1 · Workspace and tab manager · Medium

| ID / source | Change and likely files | Gallery and acceptance | Tests to add or update | Depends on · size · risk |
|---|---|---|---|---|
| W9 · review and provider report | In TabsAdapter replace raw URI fallback in summaries, including while async labels resolve. Reuse location formatting for W15. | 06 Grouped matches. Distinguish same names with known parent suffixes, use approved opaque fallback, keep identities and search intact. No provider calls on UI thread. | TabPageTest + ProviderIoTest with local twins, same-provider opaque twins, missing metadata and late results after filtering. | Location decision · M · medium, misleading origin |
| W4 · review | Adjust TabsAdapter and TabPage list/grid binding, file icons, grip, close and leading dirty dot. Replace list draft excerpt with Unsaved draft. | 03 Open list/grid and 50 Larger list rows. Align names, locations and actions at default size, grow at large text. Preserve drag, accessible actions and batch selection. | TabPageTest for dirty/clean recycled cells, draft/file, grid switch, reorder and close targets. | W9 labels, 0b · M · medium, stale rows or mis-taps |
| W15 · review | Restore aligned label/value rows in FileInfoSheet using W9 location. Keep existing expansion and copy. | 08 Summary, Expanded details, New draft. Separate state, logical lines, stored size, encoding, endings, syntax and private snapshot. Omit unavailable source fields for drafts. Preserve live counts and exact location copy. | FileOperationsTest + ProviderIoTest with dirty text vs stored bytes, mixed endings, draft, inactive opaque source and stale callbacks. | W9 · M · medium, mixing stored and live data |

**Gate M1** with duplicate names, list/grid and expanded info at 200% plus §6.

### M2 · Settings · Medium

| ID / source | Change and likely files | Gallery and acceptance | Tests to add or update | Depends on · size · risk |
|---|---|---|---|---|
| S5 · review and row setup report | SettingsActivity, KeyRowCustomizerActivity, SettingsSearch, activity_key_row_customizer.xml. Put live one/two-row previews, shared Key order and direct Add keys on Keyboard. | 40 One row/Two rows, 41 Key order, 51 Keyboard. Preview mirrors order after return. Disabling Top retains it. Both rows editable from shared destination, Quick tools stays separate. | KeyCustomizationTest and EditorSettingsInstrumentedTest for reorder, disable/re-enable, search destination, Back and two-pane state. | H3, 0b · M · medium, lost row configuration |
| S6 · review and downward drag report | KeyRowCustomizerActivity.addKeys. Match titled sheet, segmented Top/Main choice when enabled, grouped options and colored action. Keep options scrolling independently of sheet and footer. | 40 Add keys · Actions. Mid-list swipes both ways move options without displacing sheet or losing Add keys. Apply in tap order to chosen row only. Cancel leaves both intact. | KeyCustomizationTest with actual reverse drag, stable footer bounds, one/two rows, Actions and large text. | S5 entry paths · M · high, gesture conflict or wrong row |
| S12 · review | Replace generic reset_scope in SettingsActivity and values/strings.xml with category-specific impact matching data/SettingsStore reset groups. | 46 Category reset. Reader names theme, text size, line spacing and code wrapping, identifies unaffected editor/files. Each offered reset accurately names its scope. Keep key reset separate. | SettingsStoreTest and EditorSettingsInstrumentedTest compare listed effects to changed keys, cancel and confirm, including Quick tools isolation. | H3, S5 · S · medium, unintended reset |
| S14 · review | Mount the existing SettingsPreview.editorSample above Editor switches in SettingsActivity and refresh applicable display changes. | 39 Editor. Sample reflects visible preferences immediately and after reset. No live document or Reader startup. | EditorSettingsInstrumentedTest for line numbers, return, reset and two-pane refresh without scroll loss. | S12 · S · low, stale preview |

**Gate M2** with a recorded mid-list downward swipe, row persistence and reset isolation plus §6.

### M3 · Find, Reader, Editing and draft numbering · Medium

| ID / source | Change and likely files | Gallery and acceptance | Tests to add or update | Depends on · size · risk |
|---|---|---|---|---|
| R4 · review | ReaderNavigation, MainActivity, activity_main.xml. Move Contents from overlay to lower sheet and rendered Find from header to bottom above IME. | 34 Contents/Find in rendered text, 36 Back to View. Header stays available. Heading jumps, rendered matches, next/previous and Back work. Closing restores source mode, position and selection. | MarkdownReaderInstrumentedTest for both controls, IME/insets, rotation, dismiss, document switch and stale callbacks. | H3, 0b · M · high, hidden controls or stale page |
| W14 · review | Add Text tools in popup_overflow_menu.xml and MainActivity.showOverflowMenu using existing editor/TextTools MORE path. | 07 Writable/Protected Markdown, 13 More, 50 scrolled menu. Reachable in writable Edit with IME hidden or shown. Absent in View/locked, recheck editability before applying. Preserve selection and IME posture. | EditorOverflowTest for keyboard states, read-only, selection, dismiss and one-step undo. | H1, R4 integration · S · high, mutation guard |
| Q9 · review | FindBar, layout_find_replace_bar.xml, MainActivity. Add invalid-regex Help target and offline walkthrough. Keep engine detail and filter popup. | 22 Invalid expression → 28 Pattern help. Show `(trail) (fork)` and `$2 $1` turning “trail fork” into “fork trail”. Back keeps query, scope and flags. Valid input clears error action. | EditorSearchInstrumentedTest for invalid → Help → Back → correct, disabled stale replacement, IME and 200% scale. | H1, W14 integration · S · medium, losing query state |
| W10 · review + 0c restored collision | MainActivity startup/newDraft/last close and data/TabManager. Generate the lowest free positive Untitled number. Reserve open and restored titles, never the temporary recovery placeholder. | 07 New draft, 08 New draft, 56 Blank draft. Startup and repeated sole blank closes give 1 → 1 → 1. New twice adds 2 and 3. After restoring 2 and 4, New twice adds 1 and 3. Preserve restored names, order, prompt, focus and active content. | TabManagerInstrumentedTest + DraftPersistenceInstrumentedTest for 0c, gap reuse, last saved close, canceled dirty close and New during restore. | 0c, H3, Q9 integration · M · medium, restore race |

**Gate M3** with cold start, repeated closes, restored-number collisions, offline Reader, IME transitions, locked overflow and scoped invalid Find plus §6.

### L1 · Workspace and tab manager · Low

| ID / source | Change and likely files | Gallery and acceptance | Tests to add or update | Depends on · size · risk |
|---|---|---|---|---|
| W5 · review | TabsAdapter and values/strings.xml. Use localized Today/Yesterday for local calendar days, retain older dates and file times. | 03 Recent files. Correct order across midnight, year and daylight-saving boundaries. | TabPageTest with controlled timestamps and locale. | M1 · S · low, date boundaries |
| W12 · review | Center only empty Recents in the available TabPage/TabsAdapter body. | 09 Empty Recents. Toolbar and plus stay reachable. No-match and strip-off states unchanged. | TabPageTest for empty → populated → cleared and landscape bounds. | W5 · S · low, overlap |
| A3 · review + conditional tab shortcut | DocumentStatusBar, MainActivity, activity_main.xml. Left count opens existing manager only when all four labels fit fully with spare room. | 50 Optional count shortcut/Hidden status, 48 compact formats. Drop count first, no second dot, extra height or displaced keys. Header remains authoritative. | EditorTabsInstrumentedTest for count updates, tap, narrow/wide resize, large scale and status off. | Decision, W13, M3 · M · medium, crowding |

**Gate L1** with empty Recents and width transitions plus §6.

### L2 · Settings · Low

| ID / source | Change and likely files | Gallery and acceptance | Tests to add or update | Depends on · size · risk |
|---|---|---|---|---|
| S4 · review | Replace SettingsActivity Grid switch with illustrated labeled Grid/List choices bound to existing gridTabs. | 39 Tabs and navigation. Exactly one selected and announced. Manager, search reveal and reset stay synchronized. | EditorSettingsInstrumentedTest for both choices, relaunch, reset and accessibility state. | M2, M1 · S · low, preference drift |
| S15 · review | SettingsActivity Appearance and SettingsPreview. Replace size dialog with inline minus/value/plus below sample. | 37 Appearance. Live size and sample update, bounds disable correctly, Reader size unchanged. | EditorSettingsInstrumentedTest for endpoints, nonpreset value, persistence, reset and large scale. | Approved steps, M2 · S · medium, value rounding |
| S10 · review | OfflineHelpActivity.terminal/instructions and values/strings.xml. Expose separate Update launcher, Remove launcher and individual troubleshooting rows. | 44 Termux, ADB shell, Help and examples. Retain correct environment, offline examples and 45 review-before-copy. No script execution. | EditorSettingsInstrumentedTest for every row in both environments, Back and copy-only paths. | M2, L1 resource handoff · S · low, wrong instructions |

**Gate L2** with both manager layouts, font endpoints and offline CLI navigation plus §6.

### L3 · Workspace and shared themes · Low

**T1 · review and square-icon report · M · medium risk of global palette regression.** Implement only 0b-confirmed deltas in theme/EditorTheme, TabPage, JoinedTabStrip and corresponding drawables/layouts. Use separate manager selected-fill tokens for Dark `#403651` and AMOLED `#35294A`. Keep Light unchanged. Recheck selected-row title contrast against each actual fill after the change and record the measured ratios. Match count outline and clock optical size while retaining 48 dp targets. Do not globally replace unrelated colors. Frames 58–61 and 48–50/54. Extend TabPageTest for bounds and selected state, repeat 0b with paired captures and require no new clipping or contrast loss. Depends on all UI batches. **Gate L3** with the comparison matrix, selected-title contrast measurements and §6.

### V · Cross-area release verification · outstanding phase gates

Run after integration. These are release blockers for review, independent of the Low fidelity ranking. Use the [Phase 10 release decision](../phase-10-verification.md#release-decision-and-remaining-coverage) as the checklist. Record current results in a dated follow-up to that report. Files below are measurement targets and test harnesses, with no preselected production changes.

| ID / source | Work and likely files | Gallery and acceptance | Tests to repeat or extend | Depends on · size · risk |
|---|---|---|---|---|
| V1 · Phases 2/6/10, latency and frame controls | Profile core/FileTasks, MainActivity and editor/EditorView. Separate open handoff from matching draw, actual save completion from clean polling, launch from active/full recovery. Check memory, input and recurring long frame gaps with wrap on/off. | 20–21 logs/drag, 30 saving, 32 restored, 55 switching. Record first text vs completed highlighting and touch-to-display separately. Require sub-second local 100 MB median, active first, no UI stalls and budget review below. | FilePerformanceTest, InteractionPerformanceTest, SyntaxPerformanceTest and guide scroll matrix, including mixed outlier, save sizes, cold launch, tab switch and interrupted restore. Compare traces on physical 60/120 Hz. | Integrated build + hardware · L · high, emulator timing confounds |
| V2 · Phases 9/10 Reader follow-ups | Measure Reader startup in MainActivity and ReaderNavigation, cold article/SVG, cached reopen and 20 theme cycles. Isolate API 26 WebView 58 single-paragraph 5 MiB layout from equal-size split paragraphs. | 34–36 Reader. Controls within 100 ms, Back responsive during load, intact source, offline SVG, no retained growth. Report actual time to content and Find for both fixtures or explicit timeout. | ReaderPerformanceTest modes, MarkdownReaderInstrumentedTest and ReleaseReadinessTest. Add diagnostic completion timing alongside existing immediate-close and split load cases. | R4 integrated, legacy AVD · M · high, timeout masking |
| V3 · Phase 10 package checks | Rebuild app/build.gradle.kts outputs, inspect per-ABI DEX, resources, notices and native contributions. Prior splits grew about 8% vs Phase 0. | No package frame. Smoke 47 About/licences on minified build. Verify requested Rust profile in both build orders, JNI exports, alignment, offline notices and size deltas. Record signing readiness separately. | Guide release build, locked Cargo tests/Clippy, verifyNotices, lintRelease and ReleaseReadinessTest. No production signing here. | Integrated build · M · high, unsupported release claims |
| V4 · Phases 0–10 coverage gaps | Finish missing rows of design sign-off and verification guide in the follow-up report. Run x86_64 on compatible host and ARM64 controls, API 26/35/37, real authorized test provider, spoken TalkBack and outstanding manual permutations. | 03/06, 29–33, 48–55 and relevant checklist frames. Record actual runtime, focus order, spoken actions, grants, revoked access, provider names and failed writes. Packaging alone cannot close runtime coverage. | Reuse ProviderIoTest, TabPageTest and full runner. Carry forward 0a/0b evidence, add cloud, accessibility and device results with untested cells explicit. | V3 packages + test devices/accounts · L · high, unavailable coverage |

Use identical fixtures, build profiles and devices against Phase 0 `6056454`, Phase 9 `a2b1c83` where applicable and pre-fix `1c1ee4c`. Warm up once, measure at least five runs with median/range, 360 intervals per gesture and 100 input events. Target p95 within 1.05 refresh periods, fewer than 2% over 1.5 periods and input-to-draw within two periods. Investigate a full-period p95 regression, median growth over both 10% and 2 ms, peak memory growth over 10% or per-ABI APK growth over 5%. Keep worst stalls and repeats. **Gate V** with §6 and a pass, explained exception for decision, or pending status for each metric and device. Hold release on unresolved failures.

## 5. Parallel vs sequential map

| Wave | Scheduling rule |
|---|---|
| 0 | Verification can run concurrently on separate disposable devices. Serialize picker, font-scale and fullscreen changes on one AVD. |
| High | H1 → H2 → H3. All touch MainActivity. Finish all three gates before Medium. |
| Medium | M1, M2 and M3 can run in parallel on separate topic branches/worktrees with the file boundaries below. Within each batch follow row order. |
| Low | After Medium, L1 → L2 → L3. L1 and L2 share string resources. L3 touches shared theme and manager rendering and needs the final screens. |
| Release | V3 first for the final binaries. V1, V2 and V4 can collect separate logs on independent hardware. Serialize measurements on shared hardware and have one owner consolidate the report. |

M1 owns TabsAdapter, TabPage, FileInfoSheet, manager drawables and its named tests. M2 owns Settings and customization files, settings tests and shared values XML during Medium. M3 owns MainActivity, data/TabManager, ReaderNavigation, FindBar, editor layouts and its named tests. Stage any shared strings/IDs or test file changes sequentially if another batch needs them. Recheck actual file lists before parallel work. Keep one MainActivity writer throughout H1 → H2 → H3 → M3 → L1. Rebuild and rerun the combined gate after parallel integration.

## 6. Per-batch verification gate

Apply all four steps to **each** gate above before accepting the batch. Task 0 is evidence collection on the unchanged build. For implementation use a separate topic branch from the accepted base, preserve unrelated changes and record base, candidate, device, profile, test counts, failures, captures and rollback point.

1. **Build.** Check SDK, JDK, NDK, Rust targets and disposable AVD per README and the guide. Run focused tests first, then `./gradlew --offline -PoptimizedRust=true testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`. Verify the packaged optimized Rust profile for performance runs.
2. **Instrumentation.** Confirm the disposable serial using `adb devices -l`. Instrumentation clears private drafts. Follow the [install and runner steps](../verification.md#routine-checks) for both APKs, run the named suites and the entire runner with `adb -s "$ANDROID_SERIAL" shell am instrument -w xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner`. Inspect failures, skips, crashes, ANRs and JNI errors. Run benchmark modes separately. Never target personal data.
3. **Emulator.** Exercise the batch-specific scenarios above with the keyboard open and closed where applicable. Attach before/after captures paired with the named frames, repeat affected 0b cells, and check Back, rotation, touch targets, accessibility, read-only behavior and source preservation as applicable. An automated pass cannot substitute for the picker, swipe or visual checks.
4. **Independent review.** For every large, self-contained feature, assign a separate agent or subagent with fresh context who did not implement the feature. Give the reviewer the plan’s acceptance criteria and the relevant design reference. The reviewer must return a short report covering the criteria met, any gaps and supporting evidence. A fresh agent who did not build the batch checks the diff, decisions, tests and captures against every acceptance criterion and records pass/fail or missing evidence per ID. Return failures to the builder, repeat affected checks and obtain re-review. Block integration on data loss, stale writes, freezes, unbounded growth or unexplained reproducible regressions. Keep unavailable release checks visible until resolved or explicitly accepted.
