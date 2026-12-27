# Post-Phase 10 verification · 27 December 2026

Candidate `21070f6` on `codex/l1-l3-fidelity`. The [verification plan](plans/post-phase-10-fidelity.md) and [Phase 10 decision](phase-10-verification.md#release-decision-and-remaining-coverage) define the gate. The measurements cover the signed Git revision before this report. No production code changed. Revert to the original revision to reproduce the candidate.

**Hold release sign-off.** The cumulative APK size budget needs a decision. WebView 58 still spends seconds laying out one large paragraph. Physical devices, an x86_64 host, authorized cloud storage, spoken accessibility checks and production signing remain outstanding.

## V3 · Builds and packages

On macOS ARM64 with JDK 25, NDK 28.2.13676358 and both Android Rust targets, locked Cargo passed 88 tests and all-target Clippy with warnings denied. The optimized debug gate passed 41 JVM tests. Debug and release lint reported zero errors and 269 and 270 warnings respectively. Offline notice verification passed.

Built normal debug, release, normal debug again, then optimized debug and release. All 15 APKs passed 16 KiB zipalign. All 20 library copies matched the requested stripped Cargo output byte for byte. Both profiles on both ABIs matched all 67 JNI declarations and each ELF LOAD alignment was at least 16 KiB. All three temporary release copies passed apksigner verification with the Android debug key. The original release APKs remain unsigned. No production key was used.

| Unsigned APK in bytes | Phase 0 | Phase 9 | Pre-fix | Candidate | Change from Phase 0 |
| --- | ---: | ---: | ---: | ---: | ---: |
| ARM64 | 5,365,853 | 5,723,698 | 5,795,598 | 5,832,410 | +8.70% |
| x86_64 | 5,565,930 | 5,940,207 | 6,012,219 | 6,049,031 | +8.68% |
| Universal | 8,023,607 | 8,561,724 | 8,633,736 | 8,670,548 | +8.06% |

Both splits exceed 5% from Phase 0. All three grew by 36,812 bytes since pre-fix, under 0.7%. Shared ZIP entries now include 857,689 bytes of compressed DEX (+151,440 from Phase 0), 910,996 bytes of resources.arsc (+102,104) and 34,775 bytes of notices. ARM64 native code is 2,607,464 bytes (+156,408) and x86_64 is 2,824,088 (+172,952). Native sizes and notices match pre-fix. The recent increase includes 11,425 bytes of DEX and 18,992 of resource table.

## V4 · Runtime and experience

All devices were isolated, snapshot-free ARM64 AVDs at 1080 × 2280, 420 dpi with Gboard. The focused group covered ReleaseReadinessTest, MarkdownReaderInstrumentedTest, TabPageTest and ProviderIoTest where supported. Each full runner skipped the opt-in Reader benchmark once. Counts exclude the skip. API 26 excludes classes requiring newer APIs, including ProviderIoTest.

| Device | Serial | WebView | Focused passes | Full passes | Failures |
| --- | --- | --- | ---: | ---: | ---: |
| API 26 | emulator-5552 | 58.0.3029.125 | 44 | 302 | 0 |
| API 35, 4 KiB | emulator-5586 | 124.0.6367.219 | 61 | 346 | 0 |
| API 37, 16 KiB | emulator-5574 | 145.0.7632.218 | 61 | 346 | 0 |

No app crash, ANR or JNI fatal error appeared in the full runs. WindowLeaked diagnostics recurred at activity teardown for format dialogs, shortcuts and popup windows. API 37 also logged a framework floating toolbar during the wrapped gutter test. Track lifecycle cleanup separately. These logs do not establish persistent heap growth.

On the minified ARM64 split on API 35, opened Settings → About → Third-party licenses, filtered for Mermaid and opened its bundled MIT text. Provider tests exercised revoked access, read-only input, truncation, failed writes and retry behavior with synthetic providers. The [prior 0a and 0b evidence](plans/post-phase-10-fidelity.md#3-task-0--short-verification-before-implementation) covers the original Downloads extension problem and the nine theme and font-scale combinations. Subsequent H2 and L3 checks cover the corrected picker and theme behavior. Carry these forward separately from this run.

## V2 · Offline Reader

The API 26 diagnostic used WebView 58 and the exact 5 MiB fixtures from ReleaseReadinessTest and MarkdownReaderInstrumentedTest. The test-only APK invoked Back during opening, reopened immediately and sampled content height over 1,000 and Find enabled independently at roughly 20 ms intervals with a 60 s deadline. All 12 runs took 2–3 ms for opening plus immediate Back dispatch and verified the complete source after the second close. These are application state observations. They exclude physical touch delivery and display presentation.

| 5 MiB layout | Content ready in ms | Find enabled in ms |
| --- | ---: | ---: |
| 5,120 separate paragraphs | 713 (698–750) | 713 (698–750) |
| One paragraph with 5,120 long words | 12,438 (12,348–13,791) | 12,416 (12,348–13,791) |

Each row excludes the first invocation. All five measured single-paragraph runs missed the original eight-second deadline. The fixtures also differ in word length, so this establishes the workload difference without isolating paragraph breaks as its only cause. Keep this slow path open for a fix or explicit acceptance.

A second diagnostic waited two seconds into single-paragraph loading. WebView reported 90% progress and Find was still disabled every time. Dispatch through synchronous Reader close took 117 (92–139) ms after warm-up. All six Back requests succeeded and the full source matched. This includes ActivityScenario scheduling and excludes the next presented frame.

### API 37 Reader timing

Each series used a fresh process per invocation with one warm-up and five measurements. Page completion comes from WebView. SVG timing waits for a valid diagram element. Cached diagram reopen reuses the loaded view. All values below are medians (range) in ms.

| Fixture | Controls drawn | Page finished | SVG ready |
| --- | ---: | ---: | ---: |
| Cold article | 19.56 (14.81–21.66) | 198 (184–205) | — |
| Cached article | 10.03 (9.02–12.30) | 64 (60–74) | — |
| Cold diagram | 19.75 (15.12–25.76) | 321 (305–340) | 364.90 (343.05–382.98) |
| Cached diagram | 8.88 (6.90–11.77) | 9 (7–12) | 30.92 (25.97–36.63) |

Controls met 100 ms. Twenty open and theme cycles retained one WebView and one page during use. Java heap went from 5,575 to 5,575 KiB and native allocation from 32,091 to 32,035 KiB. PSS rose from 139,527 to 141,808 KiB and reached 160,340 KiB after idle. The WebView was released by idle and both weak counts were zero after destruction. Process PSS remained at 159,166 KiB. No accumulating Reader objects were observed. A single series cannot establish the cause of the residual process footprint.

## V1 · Editor timing

The timing device was the 60 Hz API 37 AVD at 1080 × 2424 and 420 dpi with animations disabled. Separate builds used the current revision, `1c1ee4c`, `6056454` and `a2b1c83`. All used optimized Rust verified against stripped Cargo outputs. The controls ran in separate temporary source trees. Phase 0 omitted two references to unavailable bookmark APIs in the test harness. No bookmarks were requested. Functional runs finished before the serialized performance matrix. Results use one warm-up and five measured runs, median (range), unless otherwise stated. File sizes are decimal MB. File opens use freshly written local cache files with warm OS caches.

### File latency in ms

| Size | Open call | First matching draw | Save call | Observed clean | Separate probe callback | Same probe observed clean |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 0 (0–1) | 16 (12–18) | 0 (0–1) | 34 (29–36) | 18 (18–23) | 35 (33–36) |
| 10 | 0 (0–0) | 18 (16–20) | 0 (0–2) | 34 (30–35) | 18 (16–22) | 36 (32–37) |
| 50 | 0 (0–1) | 33 (32–36) | 0 (0–1) | 33 (32–44) | 31 (27–33) | 36 (29–50) |
| 100 | 0 (0–1) | 42 (40–50) | 2 (0–3) | 66 (53–66) | 49 (47–52) | 60 (50–67) |

The 100 MB open passed the one-second median goal. Zero means below useful millisecond resolution. The separate test-only probe timestamps SaveCoordinator's successful afterSave callback. This includes main-thread delivery and excludes the subsequent clean poll. It does not time the underlying storage flush independently. Both series verified every saved byte.

Active-first recovery passed six of six fresh-process launches with a small active draft behind an inactive 100 MB draft. ActivityScenario launch to active draw took 289 (275–317) ms and both tabs took 398 (358–413) ms. Empty process-cold launch via Activity Manager took 491 (472–499) ms. Total PSS one second later was 62,624 (62,572–62,792) KiB and RSS was 193,744 (193,360–194,000) KiB.

### Rendering and input

On the 100 MB Rust fixture the first traversal after jumping to the last line took 19.36 (18.49–21.61) ms unwrapped and 19.23 (16.27–22.32) ms wrapped in the separate syntax probe. The final line's nonempty token list was observable at 114 (110–131) and 112 (97–130) ms respectively. Polling and main thread scheduling contribute to that measurement. It proves token availability, with presented pixels still unmeasured.

| 360 intervals × 5 passes | Frame p95 in ms | Intervals over 25 ms | Worst in ms |
| --- | ---: | ---: | ---: |
| Settled, no wrap | 16.67 | 3 / 1,800 | 33.33 |
| Settled, wrap | 16.67 | 0 / 1,800 | 16.67 |
| Mixed, no wrap | 16.67 | 0 / 1,800 | 16.67 |
| Mixed, wrap | 16.67 | 0 / 1,800 | 16.67 |

Every measured pass met the 17.5 ms p95 and under 2% long-interval targets. An additional mixed atrace run recorded zero intervals over 25 ms in either mode. The historical recurring gaps did not recur here. Process peak RSS was 424.31 (420.03–426.52) MiB settled and 425.94 (425.19–427.03) MiB mixed.

| Action, 100 samples | One row p95 / maximum in ms | Two rows p95 / maximum in ms |
| --- | ---: | ---: |
| Type | 19.64 / 28.26 | 20.54 / 27.62 |
| Caret | 19.29 / 34.22 | 18.49 / 22.10 |
| Select a tab | 21.78 / 23.52 | 21.65 / 25.14 |
| Swipe release | 23.24 / 30.87 | 21.52 / 26.53 |

All p95 values met two periods. One single-row caret maximum crossed 33.33 ms. The two-row key strip p95 was 17.30 ms. The first tool expansion took 11.47 ms once. Repeated expansion p95 was 16.88 ms. The 20-tab manager reached pre-draw in 19.68 (16.90–23.57) ms. List scrolling and grip dragging each met the frame target. The large search, safety, extra key, resize and manager group passed all 27 cases. These timings end at application callbacks. Physical touch-to-display remains pending.

### Rebuilt controls and repeat decisions

Each cell below gives the first and second series medians in ms, each with five measured runs. The second comparison changed the order of builds. Automated completions, timing ranges and test-only probe sources are retained in local verification evidence.

| Metric | Phase 0 | Phase 9 | Pre-fix | Candidate |
| --- | ---: | ---: | ---: | ---: |
| Cold launch | 416 / 426 | 462 / 462 | 457 / 475 | 491 / 471 |
| 100 MB first draw | 46 / 45 | 46 / 48 | 45 / 46 | 42 / 57 |
| 1 MB save to clean | 17 / 16 | 34 / 36 | 37 / 38 | 34 / 36 |
| 100 MB save to clean | 50 / 51 | 50 / 64 | 61 / 63 | 66 / 50 |
| Cold article controls | — | 16.35 / 15.89 | 16.01 / 20.40 | 19.56 / 17.11 |
| Cold article page | — | 172 / 176 | 189 / 185 | 198 / 185 |
| Cold diagram SVG | — | 343.57 / 362.95 | 352.53 / 354.36 | 364.90 / 346.33 |

- Cold launch exceeded the growth threshold against Phase 0 twice. The gap against pre-fix was smaller and disappeared on repeat. The small-file save-to-clean difference also persisted against Phase 0 and was present in the other controls. The callback probe shows substantial polling overhead. Profile launch and save delivery on hardware before accepting these cumulative differences.
- A third candidate check gave 49 (42–56) ms to draw 100 MB and 61 (48–67) ms to clean. The elevated second open and first save varied across runs. The Reader cold-page increase over Phase 9 also fell below the investigation threshold on repeat.
- Phase 0 produced 78 long intervals across 7,200 samples with a 216.67 ms worst gap. Phase 9 produced one and pre-fix three. Phase 0 peak RSS was 609.56 MiB settled and 608.22 MiB mixed. Phase 9 measured 415.48 and 415.25 MiB, pre-fix 422.38 and 418.53 MiB. Candidate peak growth stayed below 10% against both recent builds. Reader PSS after activity destruction was 159,796 KiB in Phase 9 and 157,405 KiB pre-fix, close to the current result.

## Minified walkthrough and disposition

The locally signed ARM64 split restored the dirty text `OrchidV4` and column 9 after force-stop on API 26 and 37. On API 35 the stock Downloads provider granted persisted read and write access (0x3) for all three test files. The walkthrough included Gboard, the overflow menu, a header swipe and landscape rotation with both files open.

- The first empty `OrchidV4.md` update raised “File changed elsewhere” without a known outside edit. The initial attempted text injection had left the document empty, verified in the UI before Save As. The conflict left the destination at zero bytes. Explicit Overwrite wrote the expected four bytes and a subsequent normal save wrote five. A second empty file, `VEmpty.md`, accepted the first edit and saved the expected three bytes. The warning did not reproduce. Capture both provider metadata observations before attributing this to a conflict detection defect. Preserve the conservative overwrite guard.
- A duplicate Save As using the existing name returned `OrchidV4.md (1)` from Downloads. Texto honored the returned name but selected Plain Text. Editing and saving that copy wrote eight bytes and left the original five bytes intact. Review Markdown detection for provider-generated suffixes separately from typed filenames.
- The ARM64 suites cover interrupted draft publication and last-good recovery. An additional API 37 test-only process deliberately killed itself on the first active draw at 301 ms, with one of two tabs bound. This explains the intentional instrumentation crash in the stop log. Both draft files and metadata survived. A fresh process drew the active tab at 313 ms, restored both tabs in order and verified every character of the 100 MB inactive document and the active note. The remaining manual checklist permutations, actual cloud grant loss and failed remote writes, spoken TalkBack and complete focus order, x86_64 runtime, physical 60/120 Hz traces and production signing are unverified. No device inference from packaging alone.

Independent review rated V1 a partial pass, V2 blocked on the legacy workload, V3 technically verified with a size exception needed and V4 incomplete. Release remains on hold.

## Stabilization follow-up · working tree based on 21070f6

These results supersede the affected observations above for the uncommitted stabilization changes. Release remains on hold.

- **Recovery.** The API 37 run exposed a race where an older draft finished between rendering a failure and handling Retry. A deterministic reproduction on API 26 persisted only “safe edit” before the fix. Retry now checks the displayed failure and active tab identity before snapshotting the current text. Both retry tests passed three times per API. They verify “safe edit latest”, unchanged source bytes and a dirty editor.
- **Downloads.** The API 35 provider returned the previous size and timestamp immediately after a write in one of 16 observations. This is a plausible cause of the original warning. For readable stock Downloads documents with an identity and at most 64 KiB of encoded output, Texto now verifies the bytes and checks metadata before accepting a new version. The final probe alternated zero and three bytes and used each returned version for the next save. All 16 saves matched their readback and their metadata 350 ms later. Tests cover competing edits on three successive query boundaries and a write-only grant with readable metadata. A revoked read grant or failed verification after a write can still leave a saved destination with an unconfirmed result. Delayed provider updates can still produce a conservative conflict.
- **Duplicate names.** The locally debug-signed minified ARM64 build on API 35 reopened the actual Downloads document as `OrchidV4.md (1)`, recognized Markdown and entered Reader. The original and duplicate retained their distinct five and eight bytes.
- **Reader.** WebView 58 took about 9.9 s for split paragraphs versus 12.4 s for a single paragraph using matched long words. A temporary CSS experiment did not meet the eight-second deadline and was discarded. Delayed loading feedback now appears after 500 ms for slow requests. The API 26 diagnostic verified visibility before and after a theme change, dismissal at completion and exact source preservation. Legacy layout latency remains unresolved.
- **Window lifetime.** Editor and Settings sheets and tab manager popups are dismissed on teardown. No WindowLeaked, app crash, ANR or JNI fatal diagnostic appeared in the final full logs. Two earlier focused runs still logged Android 37's RemoteFloatingToolbarPopup. Keep that framework warning under observation.
- **Test synchronization.** A resize cancels edge gestures. Scrubber tests now wait for a focused viewport with stable height. The Settings test waits for resume after closing help. All five previously interrupted or failing cases passed three times on each API before the recovery fix.

| Final full runner | Passed | Opt-in Reader skipped | Failed |
| --- | ---: | ---: | ---: |
| API 26 | 304 | 1 | 0 |
| API 35 | 351 | 1 | 0 |
| API 37 | 351 | 1 | 0 |

The final optimized build passed 41 JVM tests, offline notices and both lint tasks with 268 debug and 269 release warnings and no errors. All six APKs passed alignment and optimized library comparisons. The unsigned ARM64 and x86_64 splits were 5,832,834 and 6,049,455 bytes. An isolated API 37 repeat measured cold launch at 468 (463–540) ms, 100 MB first matching draw at 52 (44–57) ms and save to clean at 66 (50–68) ms after warm-up. The prior budget and physical device exceptions still apply. Independent review found no further blocker in the changes.
