# P7.1 repository audit and private release preparation

Audit date 28 December 2026. Candidate source is local main at `160dc2a`,
26 commits ahead of the local `origin/main` tracking ref. The working tree was
clean at intake. P7.1 has no matching tracked plan, so this pass covers tracked
source and history, build and packaging, release regression checks, and the
decisions required before distribution. The audit used local data and made no
remote changes.

**Private distribution approval is pending.** The dedicated Texto signing key
passed local backup recovery. The [signed APKs and Pixel 9a upgrade](#signed-apks-and-pixel-9a-upgrade)
passed verification on 29 December 2026. The final private APK is
`xyz.kalalokia.texto 1.0.0 (2)`. Earlier unsigned results below describe
the original candidate.

## Original candidate and evidence

- Application ID `xyz.kalalokia.texto`, version `1.0.0 (1)`, minimum API 26,
  compile and target API 35. Release uses R8, resource shrinking and optimized
  Rust for arm64-v8a and x86_64. The separate device variant uses the local debug
  key and the `.device` application ID.
- Offline Cargo passed all 90 tests and all-target Clippy with warnings denied.
  The optimized Android debug build, test APK, release APKs, 42 JVM tests and
  `verifyNotices` passed. Debug and release lint each reported 0 errors and
  52 warnings. The largest groups were layout inflation, touch accessibility
  and overdraw.
- All six debug and release APKs passed 16 KiB ZIP alignment. All eight
  packaged editor libraries matched their corresponding NDK-stripped Cargo
  release outputs byte for byte. The 67 JNI names per release ABI matched
  the Kotlin external declarations. All three device APKs passed signature
  verification and ZIP alignment. Device lint reported 0 errors and 54 warnings.
- On a fresh disposable API 37 ARM64 emulator with 16 KiB pages, the Android
  runner reported 384 tests with no failures in 314 seconds. The opt-in Reader
  benchmark was skipped by assumption, leaving 383 passing tests. The
  minified ARM64 device APK cold-launched successfully. Logcat showed two
  framework `RemoteFloatingToolbarPopup` leaked-window diagnostics and no
  matching app crash, ANR, fatal signal or JNI error. The emulator was shut
  down after testing.
- `bundleRelease` failed in `buildReleasePreBundle`. With ABI APK splits
  and optimized shrinking enabled, R8 emitted three shrunk resource archives
  and bundle packaging expected one. This is a separate gate for a bundle
  distribution channel. A temporary Gradle init script set
  `android.splits.abi.enable = false` in `androidComponents.finalizeDsl` for
  the bundle invocation. This built an unsigned 7,905,031-byte AAB with both
  libraries and offline notices. The archive passed ZIP integrity checks.
  The supported bundle build path is documented below. Installable APK
  validation remains open.
- The release mapping is at `app/build/outputs/mapping/release/mapping.txt`.
  Retain it privately alongside the exact signed artifact and its checksum
  when preparing a distributable build.

| Pre-policy unsigned release APK | Bytes | Growth from Phase 0 | SHA-256 |
| --- | ---: | ---: | --- |
| arm64-v8a | 5,467,942 | 1.90% | `6205e6def98a58f2b2edb8043ec6eef2bb0cbcbecf7f0dc6c5222d6db5f3afdc` |
| x86_64 | 5,685,187 | 2.14% | `7470577bd3ad774450ef9e072e6741ed514a9a76174d538de709b2eaddccf2f2` |
| Universal | 8,306,704 | 3.53% | `bf69901c317cb686a1f99a8244891142246a41eb3c699e37fa043ef2e0ddcb15` |

All three are within the 5% cumulative [package budget](device-readiness.md#size-and-packaging).
Generated APKs are under `app/build/outputs/apk/`. The first experimental
bundle used the temporary override described above. Its SHA-256 was
`f4327e6a0f31ca8551fcceef19bd2a903b3839479abf0a4f21c88d2af77aade6`.
Use the repository build command below for subsequent bundles.

## Unsigned release builds

After resolving dependencies with the [build toolchain](../README.md#prerequisites),
run the two packaging modes in separate Gradle invocations.

```sh
./gradlew --offline :app:assembleRelease
./gradlew --offline -PbundleBuild=true :app:bundleRelease :app:verifyNotices
```

The first command produces the two split APKs and the universal APK. The
second produces `app/build/bundle/outputs/bundle/release/app-release.aab`.
The bundle build keeps its intermediates in `app/build/bundle/` and skips
standalone APK splitting to give R8 one resource archive. It includes both
ABI libraries and permits config APKs by ABI. Both modes use the same
application ID, release optimizations and unsigned release configuration.
The bundle omits embedded Git revision metadata. Keep the source commit and
artifact hash privately.
The AAB contains its R8 mapping. External mappings are under
`app/build/outputs/mapping/release/` for the APKs and
`app/build/bundle/outputs/mapping/release/` for the bundle.

The wrapper pins the published Gradle 9.3.1 binary distribution checksum.
For checksum comparisons, use the same checkout and toolchain. This pass
uses AGP 8.13.2, JDK 25.0.4.1, NDK 28.2.13676358, Rust 1.100.0 and
cargo-ndk 4.1.2 on macOS ARM64. [Gradle release checksums](https://gradle.org/release-checksums/)

Before the backup policy change, the first build in the isolated bundle
directory and a forced rerun with a standard APK build between them produced
byte-identical AABs. The APKs
reproduced all three hashes in the table above. The unsigned AAB is
7,909,511 bytes with SHA-256
`384d98776671f2c7433aea32f66d995cae653790bbc7ac7fd563caa3b5517351`.
Bundletool 1.18.1 validated it and reported 16 KiB native page alignment.
Both native libraries matched the universal release APK, the notices
matched the source asset, and the archive contained neither signature
entries nor embedded Git metadata. No signed installable APKs were
generated from the bundle in this pass.

## Backup and storage permissions

**Only Texto settings are eligible for backup and transfer.** Draft text,
draft metadata and Recents remain local. Picker-based editing uses document
URI grants, and direct shared-storage paths retain their permission flows.

| Workflow | Access needed and what the code does |
| --- | --- |
| New tabs, recovery, preferences and Recents | Uses the private app sandbox. DraftStore writes text and metadata to `filesDir/drafts`. Settings and Recents use separate shared preferences. No shared-storage grant or Android backup is needed. |
| Open and Save As through Android's picker | MainActivity uses `OpenDocument` and `CreateDocument`. DocumentFiles consumes the returned `content:` grants and attempts to persist them. Opening requires read access, and overwriting requires write access or a new Save As grant. Pipe inputs and provider write staging use private cache. This also covers Downloads and other providers that expose these operations. |
| External Open with or Share | Granted `content:` files use the same provider path. Shared inline text needs no storage grant. A temporary read grant may support the initial View session but leave the source unavailable after restart. |
| Terminal launch and raw paths | The launcher prefers `termux-open` for regular files when available. Its fallback sends `file:` paths, as does directory launch with `texto .`. The activity also accepts string paths in `extra_files`. These flows read, enumerate and save using filesystem access. The terminal's access does not grant Texto access to the same path. Raw files already accessible to Texto need no additional permission. |

Picker grants can be lost or revoked. Keep the existing read-only and Save a
copy flows when a source is no longer writable. The CLI instrumentation
fixture exercises private files in Texto's sandbox, so it does not establish
shared-storage CLI behavior. The historical physical Downloads pass used the
picker without an all-files grant.
[Android document intents](https://developer.android.com/reference/android/content/Intent#ACTION_OPEN_DOCUMENT)

| Current manifest entry | Needed for |
| --- | --- |
| `MANAGE_EXTERNAL_STORAGE` | Optional direct access to otherwise inaccessible shared-storage paths on API 30+. MainActivity offers Settings access and retries only after a `file:` open reports permission denied. Directory enumeration happens earlier and can report no files when access is missing. Android still restricts some locations with all-files access. |
| `READ_EXTERNAL_STORAGE` and `WRITE_EXTERNAL_STORAGE` | Both declarations have `maxSdkVersion="29"` for legacy direct shared-storage access. The raw-path retry requests both when running on API 26–29. The picker uses URI grants. |
| `requestLegacyExternalStorage` | Android 10 legacy-mode support for direct paths. Android 11+ ignores it for this target SDK. It can go away along with the legacy direct-path permission branch if that workflow is retired. |

The manifest retains all-files access for direct paths on Android 11+ and
the legacy mode flag for direct paths on Android 10.
[Android 11 storage changes](https://developer.android.com/about/versions/11/privacy/storage)
[All-files access](https://developer.android.com/training/data-storage/manage-all-files)

The main manifest enables backup with a single-file allowlist.
[`backup_rules.xml`](../app/src/main/res/xml/backup_rules.xml) covers API
26–30. [`data_extraction_rules.xml`](../app/src/main/res/xml/data_extraction_rules.xml)
applies the same allowlist to cloud backup and device transfer on API 31+.
The only included app data is `texto_settings.xml`. The rules leave
`filesDir/drafts` and `texto_recent_files.xml` outside the allowlist.
Local recovery still uses the same files. The isolated device variant has
`allowBackup="false"` and inherits the settings-only rules for device
transfers on Android implementations that still allow them.

After the policy change, the three unsigned APKs and the unsigned AAB
rebuilt successfully. Their compiled manifests link to the settings-only
rules and cap both legacy permissions at API 29. The compiled XML rules
were checked inside all four artifacts. The APKs passed 16 KiB ZIP
alignment, Bundletool validated the AAB, release lint reported 0 errors
and 52 warnings, and `verifyNotices` passed. Each APK grew 808 bytes from
the pre-policy build and remains within the package budget. The updated
AAB is 7,910,333 bytes with SHA-256
`f59d843052d5014c4c6c2c0eb4f59841a739c7222f27ed3641905f95b5f0b6f0`.

### Disposable emulator checks · 28 December 2026

Runtime checks use the normal debug-signed app and synthetic fixtures on
fresh ARM64 AVDs. The production AAB and APKs remain unsigned. Backup
tests use local transports with network disabled and no Google account.

- On API 37, Android LocalTransport restored a seeded tab-width preference
  after uninstall and reinstall. The private draft payload and Recents
  preference file were absent after restore. The API 37 draft recovery
  suite passed all 21 tests.
- On API 37, LocalTransport with `is_device_transfer=true` also restored
  only the seeded settings. This flag makes the transport advertise
  Android's device-transfer mode. It exercises the framework policy on
  one emulator. Google's D2D transport accepted the backup but returned
  `-1000` on both install-triggered and explicit restore on that image.
  On API 35, Google's test transport also accepted backup, but reported
  restore set `0` and left the reinstalled app without the settings fixture.
  End-to-end Google device transfer remains unverified.
- On API 29 and API 30, LocalTransport exercised the legacy backup rules.
  Reinstall restored the seeded tab width on both images. The synthetic
  draft payload and Recents preference file were absent before first launch.
- On API 29 and API 30, the shipped terminal launcher opened synthetic
  shared files in View mode after the storage grant. Access was unavailable
  before the grant. API 29 used the legacy read and write grants. On API 30,
  the installed permission list omitted both legacy permissions and the test
  granted all-files access. On each API, the restored tab width determined
  the number of spaces inserted by the Tab extra key. Byte comparisons
  confirmed the original file before Save and the expected edited file
  afterward. Launching a directory opened both fixture files in View mode.
  The terminal tests exercised the raw path fallback using the emulator shell.
- On API 37, the shipped terminal launcher opened a synthetic shared file
  in View mode after granting all-files access. Editing kept the source
  bytes intact until Save, then wrote the expected bytes. Launching a
  directory opened its two files in View mode.

The four AVDs were shut down. Release APK and AAB hashes matched the
pre-test artifacts.

### Google transport follow-up

Retried Google's documented test-mode transport on fresh API 37 Google
Play ARM64 images. Texto's backup succeeded and Android received a nonzero
restore-set token. On reinstall, Google's transport rejected
`startRestore` with `-1000` and logged `Can't restore from D2d Transport`
before Android invoked the app restore agent.

A separate, disposable control app with default Android backup and one
synthetic private file reproduced the same failure. Its marker restored
through LocalTransport and was absent after Google's transport rejected
restore. This places the observed failure at the transport boundary. The
cause within Google's transport remains unknown. Texto's settings-only
rules were untouched and the framework transfer simulation remains a pass.

Both Play images completed provisioning at boot, had zero accounts and
exposed no initialization or copy-data activity in the checks. The
documented single-emulator D2D test has no account prerequisite. Google's
consumer copy flow runs during device setup and excludes apps installed
outside Google Play, so these images and the sideloaded debug build did not
provide an end-to-end migration test for Texto. No account was added.
End-to-end Google transfer remains unverified.
[Android backup and D2D test procedures](https://developer.android.com/identity/data/testingbackup)
[Google's device setup copy behavior](https://support.google.com/android/answer/13761358)

[Android Auto Backup and transfer rules](https://developer.android.com/identity/data/autobackup)
[AOSP LocalTransport flags](https://android.googlesource.com/platform/frameworks/base/+/b6f2f924db65f74da85f0beb909bb26584af2768/packages/LocalTransport/src/com/android/localtransport/LocalTransport.java)

## Repository and product review

| Area | Finding and release action |
| --- | --- |
| Repository contents | Checked 975 unique Git blobs reachable from local refs for common private-key headers and GitHub, AWS and Slack token shapes. Zero matches. History filenames showed no keystores, local Gradle properties or APK/AAB outputs. This was a targeted text-pattern check. If visibility ever changes, inspect binary assets, screenshots, author metadata and historical refs for material unsuitable for publication. |
| Build inputs | Cargo dependencies are locked, the Gradle catalog versions Android dependencies, and the wrapper version and checksum are pinned. A clean temporary copy rebuilt the unsigned AAB byte for byte using the existing offline toolchain caches. A fresh toolchain installation remains open. No checked-in CI workflow was found. |
| Notices and source licensing | Offline notices passed the dependency and Mermaid digest checks. No first-party license file was found. Choose source licensing terms separately if source distribution is planned. Review the bundled notices when dependencies or assets change. |
| Backup and recovery | Local settings-only backup and restore passed on API 29, 30 and 37. The API 37 framework transfer simulation passed. Google's end-to-end D2D check remains open after the test transport failed to restore on API 35 and 37. |
| File permissions and incoming intents | The manifest retains all-files access and caps legacy storage permissions at API 29. Document-provider opens use URI grants. The two `UnsafeIntentLaunch` lint paths go from a shared URI to a scheme-checked write-permission query. The cited sink is the URI permission check. |
| Offline Reader | WebView file, content and network loading are disabled. Mermaid uses strict mode. Reader links with HTTP, HTTPS or mail schemes can hand off to another app. Settings also links to the repository, so review that destination before distributing a build to users without repository access. |
| Data integrity and lifecycle | Regression coverage targets stale save and Replace All, protected files, provider error paths and recovery. The verification guide documents remaining limits on provider atomicity and source change detection. Android floating toolbar teardown diagnostics still appeared twice in the current emulator run. Recheck on physical hardware. |
| Device and performance | The earlier Pixel 9a measurements and Android 8/15/17 results apply to the builds in the [device report](device-readiness.md). The [WebView 58 Reader slowdown](#legacy-reader-profile) is an accepted P7.1 legacy exception. x86_64 runtime is deferred. The physical TalkBack and Google Drive checks are recorded below with their remaining gaps. |

## Acceptance checklist for a private release

### Final local verification

- **Build.** A clean temporary copy of the candidate rebuilt all 49 bundle
  and notices tasks with the installed offline toolchain. The unsigned
  AAB matched the candidate SHA-256 above. This verifies a second source
  tree and fresh project outputs with the same host and dependency caches.
- **API 37.** The optimized debug app passed all 163 focused Android
  tests, including provider save failures and revoked-grant fixtures,
  selection and editor controls, Settings and offline Reader on WebView
  145. A Gboard smoke test preserved the same draft text when the
  keyboard was shown and then dismissed. The private repository URI
  resolved to the browser locally and was never visited. Repository
  access for the eventual audience still depends on their permissions.
- **API 26.** All 31 release-readiness and offline Reader tests passed on
  WebView 58.0.3029.125. Three isolated 5 MiB long-word Reader runs
  preserved the complete source and reached readiness in 12.163, 12.151
  and 12.139 seconds. The 12.151-second median exceeds the 8-second target.
- **Toolbar.** API 37 logged five `WindowLeaked` diagnostics at the
  framework's `RemoteFloatingToolbarPopup.onShow` during editor and
  selection tests. The affected scenarios passed. The separate physical
  run below did not reproduce the diagnostics.
- **Upgrade.** On a fresh disposable API 37 emulator, an in-place debug
  update from `160dc2a` to the P7.1 candidate restored the exact published
  dirty draft, retained its settings and Recents, and preserved the
  all-files grant and source bytes. This exercised shared debug signing
  and the same application ID. See the separate production upgrade below.
- **Artifacts.** All three unsigned APKs identified as
  `xyz.kalalokia.texto` version `1.0.0 (1)` and passed 16 KiB ZIP alignment.
  The ARM64 and x86_64 splits each contain their expected ABI, and the
  universal APK contains both. The AAB remains unsigned.

Both disposable emulators were shut down. The unsigned release APK and
AAB checksums were unchanged.

### Legacy Reader profile

The baseline used the existing opt-in `ReaderPerformanceTest` workload
on the disposable ARM64 API 26 emulator, WebView 58.0.3029.125, with
optimized Rust. It opens and immediately closes Reader, reopens the 5 MiB
document containing 5,120 long words in a single Markdown paragraph, waits
for content and Find, and compares the full editor source after closing.

The traced baseline took 12,431 ms to readiness. Markdown preparation
took 63 ms for the completed request, including 32 ms in the native
renderer. The WebView load call returned in 71 ms. The Android scheduler
trace observed about 10.6 s running on Chromium's renderer thread before
page completion. A separate debug-only Chromium timeline showed one
`FrameView::layout` lasting 11,857 ms, with 11,834 ms of thread time.
The timeline used a deliberate delay to attach the local debugger, so its
overall test duration is excluded from the benchmark comparison.
The local timeline is at `build/p7-1-reader-profile/legacy-webview-cdp.json`.

The experiments ran in a temporary source copy. Each timing below is
one invocation and all completed with exact editor source preserved.
Height is WebView's reported content height for the test viewport.

| Experiment | Ready, ms | Content height |
| --- | ---: | ---: |
| Traced baseline | 12,431 | 3,594,319 |
| Comment separators after every soft break | 12,428 | 3,594,319 |
| Comment separators after every eighth soft break | 12,362 | 3,594,319 |
| Comment separators after every 64th soft break | 12,467 | 3,594,319 |
| Empty inline spans after every eighth soft break | 12,439 | 3,594,319 |
| Normal word breaking with `overflow-wrap: break-word` | 12,508 | 3,594,319 |
| Horizontal overflow hidden only at the root | 12,911 | 3,594,319 |
| Horizontal overflow visible on both root and body | 13,262 | 3,594,319 |
| Left-to-right bidi override on the paragraph | 12,799 | 3,594,319 |
| `word-break: break-all` | 9,868 | 3,539,023 |
| Untraced baseline repeat | 12,489 | 3,594,319 |

**Accepted P7.1 legacy exception.** The WebView 58 single-paragraph 5 MiB
workload exceeds the 8 s target and retains the existing Reader behavior.
This acceptance applies to that measured legacy workload. The faster
`break-all` trial also exceeded the target and produced a shorter layout.
No Reader code or CSS change was retained.

The same unmodified benchmark on API 37, WebView 145.0.7632.218, took
890, 728 and 737 ms (median 737 ms). Each run preserved the source. This
separates the observed WebView 58 performance gap from the current test
image. Intermediate WebView versions were outside this comparison.

### Pixel 9a TalkBack and toolbar check

On the physical Pixel 9a (API 37), the isolated minified ARM64 device-test
APK had SHA-256 `85bc7ebd7da7535b73ba9a285aa10292056f13165c5472869781f08c3ec1e24a`.
Only a synthetic draft was exercised. With TalkBack 17.2, the listener
confirmed “Selected LF, Unix and macOS” in Edit mode and the selected state
of the current Syntax choice. The Find attempt announced its query edit
box. The resize announcement was left unverified at the user's direction.
TalkBack was restored to its original off state.

With Gboard shown, typing Z on a selected word replaced it once. Undo
restored the exact test text and the toolbar was absent afterward. Three
rapid selection, Back and reopen cycles with Gboard shown and two with it
hidden preserved the draft and left no visible toolbar actions after reopen.
The app-scoped capture contained no toolbar leak or fatal diagnostic in this
session. The prior emulator diagnostics remain on record.

### x86_64 runtime host check

This Mac is Apple silicon. The installed Android Emulator 37.3.10
contains ARM guest executables only, and all installed Android images are
ARM64. For the standard accelerated x86_64 Android runtime check, use a
separate Intel or AMD host with an x86_64 Android image and virtualization
available. macOS binary translation or a Linux container would leave the
Android runtime and JNI loading path untested.
[Android Emulator acceleration requirements](https://developer.android.com/studio/run/emulator-acceleration)

The unsigned x86_64 release APK passed 16 KiB ZIP alignment. Its native
library is x86-64 ELF64 with 16 KiB-aligned load segments and all 67
expected JNI symbols. It matches the library in the optimized x86_64
debug APK byte for byte. Runtime coverage is deferred until a separate
x86_64 host is available.

On the separate host, use a disposable x86_64 AVD and the optimized
`app-x86_64-debug.apk` and matching `app-debug-androidTest.apk`. Confirm
`ro.product.cpu.abi` is `x86_64` before installing, then start with
`NativeLibInstrumentedTest` and `ReleaseReadinessTest` using the
[instrumentation procedure](verification.md#routine-checks). This can
verify the native library at runtime while the release packages remain
unsigned.

### Google Drive save, reopen and grant revocation

The physical Pixel 9a ran the isolated device-test APK in Android Private
Space. Android reported both the Drive document provider and the recipient
of the persisted read/write grant in that profile. The test used one
synthetic document and the authorized Private Space Drive account.

1. Save As created the fixture and persisted its read/write grant. The
   first in-place Save showed an unexpected external-change prompt, with
   no intervening edit by another client in this run. After confirming
   Overwrite for the fixture, closing its tab, and force-stopping the
   Private Space app, cold reopen using the persisted URI returned the
   exact edited text. An ordinary Save after that reopen completed without
   a conflict prompt. The follow-up below reproduced delayed publication
   of the Drive version and verified a fix.
2. A new edit was left unsaved. With approval, Android Files removed
   exactly the synthetic Drive document. Android's grant listing showed
   its persisted read/write grant disappear. Texto disabled Save, offered
   Save a copy, and kept the full unsaved text. A second cold launch
   restored the same draft read-only. The synthetic recovery draft stays
   in the isolated app in Private Space.

#### First-save conflict follow-up

On the same phone in Private Space, Drive initially reported a zero-byte
document after writing the 39-byte fixture. Texto verified the written
bytes and observed the correct size about 120 ms later. The metadata
advanced again before the first in-place Save. Waiting for the first
metadata update alone reproduced the warning.

For a readable Google Drive Save As of at most 64 KiB, Texto now retains
a digest of the verified encoded bytes for the next live overwrite. It
checks the same document identity, write permission, exact length and
digest, and stable metadata before accepting a later metadata revision.
The destination fingerprint and bytes are checked again immediately
before writing. Draft metadata still stores only the original source
fingerprint. Other providers retain their previous checks. Android's
provider write API has no atomic compare-and-write operation.

The first in-place Save on the physical Private Space fixture succeeded
without a warning even though the metadata advanced, and cold reopen
returned the exact edited text. The temporary test package was installed
only in Private Space. All five focused provider tests passed on a
disposable emulator's Private Space, covering delayed publication and
same-length competing writes both before and between the pre-write checks.

#### Unsigned release artifacts with the Drive fix

The local rebuild used the standard APK and bundle commands in separate
offline Gradle invocations. The unsigned candidate was
`xyz.kalalokia.texto 1.0.0 (1)`, with minimum API 26 and target API 35.
Release lint reported 0 errors and 52 warnings. Offline notices passed.

| Artifact | Bytes | SHA-256 |
| --- | ---: | --- |
| ARM64 APK | 5,485,134 | `87cca5e61866bb845fb57230ba145a62e31fca6950d51aa13f5a868c533c62e5` |
| x86_64 APK | 5,702,379 | `70f78e0c3f3c37d0b27478657a24d28d1af8aa4e2124f32493b861366bdc717c` |
| Universal APK | 8,323,896 | `080385d613a3aea02d4929c2d2fe4b246dde7dcdf6c38d8d56156f41a6a1fd4a` |
| AAB | 7,913,390 | `fb64cf89b8e9f7c8eaf33c5eddf8c305d9cf7048af7b408c8b54a1fe555c74d8` |

All four archives were unsigned. All APKs passed 16 KiB ZIP alignment.
Bundletool validated the AAB and its 16 KiB alignment configuration. The
packaged native libraries matched stripped Cargo release outputs and had
16 KiB ELF load alignment and all 67 expected JNI exports per ABI. The
compiled settings-only backup rules, legacy permission caps, offline
notices and R8 mappings were checked. The AAB omitted Git metadata.
The three APKs remain within the 5% Phase 0 size budget.
Forced rebuilds of both packaging modes reproduced all four hashes
byte for byte on the same machine and toolchain.

### Private APK signing on macOS

Build the unsigned APKs with `./gradlew --offline :app:assembleRelease`.
Run `python3 tools/sign-apks.py` to check the package, versions, ABIs,
alignment and embedded Git revision without accessing Keychain.
The default is 1.0.0 (2). For the private upgrade baseline 1.0.0-rc1 (1),
add `-PupgradeBaseline=true` to Gradle and `--baseline` to the checker.
Both builds use the same code, so the test covers package replacement
and data retention. Update the expected versions in the checker when
changing the release versions in Gradle.

For an approved upgrade test, run `python3 tools/sign-apks.py --sign --baseline`
first, then `python3 tools/sign-apks.py --sign` for the final APKs from a
clean checkout with SDK Build Tools 37.0.0 and cached build dependencies.
It runs the offline release build and uses the `texto-release` alias in
`~/.android/keystores/texto-release.jks`. The login Keychain item uses
service `xyz.kalalokia.texto.release` and the alias as its account.
Keep the recovery password separately from the encrypted backup.

After all three signatures match the pinned certificate, archive
`app/build/outputs/private-apks/<versionCode>-<commit>/` privately before
running Gradle clean. Keep the R8 mapping private. The script refuses to
overwrite an existing release directory.

### Signed APKs and Pixel 9a upgrade

On 29 December 2026 both APK sets came from commit
`46bdb36ae8b1fe453b2aee2d6b8484d4cff199a5`. All six passed package,
version, ABI, embedded revision, 16 KiB ZIP alignment, checksum and v2/v3
signature verification. The production certificate SHA-256 was
`dfb79d4e99e11855da8e50feb817a4370f980cf3a08689b997c105bb795c51d7`.
Each private output directory contains its own `SHA256SUMS` and R8
`mapping.txt`. Both mappings had SHA-256
`f8f816cf3e4bd40c11d85651b3274fe33e7f61dbf83f24093f702b2e48db2fcc`.

| Version (code) | APK | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| 1.0.0-rc1 (1) | arm64-v8a | 5,557,185 | `b968b1501e86e4fd362ca7721f2b956b315df5e7f18208bd3fb5deb4a53ed35e` |
| 1.0.0-rc1 (1) | x86_64 | 5,774,270 | `cb504547787ad4415c523b2679abb4319d51f98a74a6d66c41adccd783d026b4` |
| 1.0.0-rc1 (1) | universal | 8,395,787 | `38c8c68c7ac690dbf3bf2a5586408e02cd620449830003d2fe76014aefe8423f` |
| 1.0.0 (2) | arm64-v8a | 5,557,185 | `906e431111ddef2618600eeb8914f8a40ed991f4529a2282c07170e1d67ef08d` |
| 1.0.0 (2) | x86_64 | 5,774,270 | `e83d087bec442d2dd591e6a2ad1a0d973f96d65e8769c1dc5d09468d3c625465` |
| 1.0.0 (2) | universal | 8,395,787 | `6e155330ccc3426414aca87dd8794ad848b807718b170c9428ff758ef6fd88ca` |

#### Private Space installation and data retention

The previous installation used the Android debug certificate. With explicit
approval it was uninstalled across personal, work and private profiles.
The production ARM64 baseline was installed fresh only in Private Space
on the Pixel 9a (API 37). The retention checks start at that baseline.

- An edited synthetic draft survived a baseline cold restart. The test
  enabled Show whitespace and opened a synthetic local file through the picker.
- The in-place update from code 1 to 2 preserved the first install time,
  data directories and signing certificate. The installed APK matched the
  final ARM64 SHA-256. Personal and work profiles showed Texto as uninstalled.
- The exact draft text, unsaved marker, cursor at line 1 column 6, three tabs,
  active file, Recents entry, preference and persisted read/write URI grant
  survived. The source retained its original contents. Show whitespace was
  returned to its initial setting. No Texto crash or ANR appeared in the
  event log during the test.

#### Same file through two Android providers

Both Private Space picker routes granted persisted read/write access
(`0x3`). The document flags differed for the same 24-byte synthetic file.

| Picker route | Provider | Flags | Observed behavior |
| --- | --- | ---: | --- |
| Recent | Media Documents | 65540 | Read-only before and after upgrade, Save a copy available |
| Device storage → Download | External Storage Documents | 65862 | Editable on the final build, in-place Save succeeded |

Only the second provider set `FLAG_SUPPORTS_WRITE` (`0x2`). Texto correctly
honored the provider capability in addition to the URI grant. Editing left
the source intact until explicit Save. Reading the source confirmed the
saved change. A second explicit Save restored the original 24 bytes, verified
byte for byte. The additional tab was closed. No app change was needed.

### Deferred release decisions and environment checks

1. Archive the signed APKs, checksums and private mappings before Gradle clean.
2. Verify end-to-end Google device transfer in a future Play test. Review the
   private repository link with the intended user permissions.
3. Verify runtime behavior on x86_64 when a separate host is available.
   The additional spoken Find
   check was deferred. Use the [verification guide](verification.md) and
   [physical device checklist](physical-device-testing.md).
4. Review release notes and approve distribution explicitly. The candidate
   includes tablet-aware searchable Settings and offline Help, tab management
   and bookmarks, Find and Replace previews, optional smart typing and
   customizable keys, offline Markdown and Mermaid, and draft recovery with
   explicit saves. The notes need the intended audience and comparison build
   before they can serve as a changelog.
