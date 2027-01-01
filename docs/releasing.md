# Release checks

1. [Choose the version](#version-policy), build code and channel. Check the tree name against the release history for that major.minor series. **Only the maintainer decides whether to run a beta.** Never require an intervening beta or infer permission to publish one.
2. [Prepare the release notes](#writing-release-notes), changelog, Fastlane entry and matching app metadata. Check the assembled preview.
3. [Run local and CI checks](#build-and-verify) on the reviewed revision. Test a [fresh install and upgrade](verification.md#installation-and-upgrades) from the previous stable on a disposable emulator. Include other supported upgrade paths as needed. Use matched disposable signing keys for rehearsal and record actual certificate verification separately.
4. Obtain approval for [hosted rehearsal](#rehearse-on-github-actions). Run unsigned and digest verification on the same protected revision. Review evidence, pinned tools and readiness before requesting permission to sign and push the tag. Restart if inputs change.
5. [Verify the signed manifest](#signed-tag-and-approvals), remote tag and commit. Follow the existing workflow controls, mapping recovery check, 24-hour window and separate signing and publication approvals.
6. [Disable production](#return-production-to-idle) after every attempt. After publication, independently [verify the public APK](installation.md), checksum, signer, build, release links and channel placement. Repeat the [upgrade checks](verification.md#installation-and-upgrades) with the official previous and new APKs on a separate disposable emulator. Record the outcome and unresolved issues, then clear candidate approvals with permission.

For a failed attempt, stop and inspect the tag, draft, artifacts and approvals before retrying. For a bad public release, pause further promotion, preserve evidence, identify affected users and prepare a warning and workaround for maintainer approval. Ship a reviewed fix with a new version and higher code through the same checks. Never move a published tag or replace published assets.

## Version policy

Use a patch for compatible fixes, a minor version for compatible features and a major version for breaking changes to supported behavior, file compatibility or upgrade requirements. Increase the build code beyond every code used across channels, including retired builds. Check the actual inventory before assigning a code.

**Tree names.** Each new major or minor release starts a series with a unique tree name suited to that release. Names need not follow alphabetical order. Aspen covers all 1.0.x patches. Both 1.1.0 and 2.0.0 require fresh, distinct names. The theme reflects the idea that editing digitally can save paper and trees. Keep the same name across patches and any approved beta for the same target release.

GitHub Actions is the build, signing and publication path for official APKs. Local builds support development and testing. Reserve local Docker builds for toolchain changes or troubleshooting. The manual rehearsal has no publication rights. The separate [stable workflow](../.github/workflows/release.yml) is restricted to the reviewed stable tag and requires protected environments.

Start with a clean checkout of the reviewed commit. Record the commit, application ID, version name, code and expected signing certificate. Use a fresh code higher than every previous build. Keep existing tags immutable.

## Prepare a stable record

From the repository root, write one UTF-8 file with LF line endings at `docs/releases/vX.Y.Z.md`. Check the maintainer’s private build inventory and fetch the published tags first. The example below is synthetic and reserves no code.

```markdown
---
format: 1
version: 1.0.1
build: 6
codename: Aspen
channel: stable
date: 2030-01-15
---

## Fixes
- Fixed a missing cursor after reopening a document.

## Fastlane override
Fixed a missing cursor when reopening a document.
```

Use a sentence for one change or bullets for several. Group bullets under level-two headings. Shared `## Before updating` and `## Known issues` sections appear in every destination. Optional `## GitHub override`, `## Changelog override` and `## Fastlane override` sections replace changes only, ending at the next level-two heading. Use level-three headings for groups within an override. Keep the store entry within 500 characters including its final newline. Review translations separately.

For the synthetic example, the commands would be

```sh
python3 tools/release/manage.py prepare docs/releases/v1.0.1.md
python3 tools/release/manage.py check docs/releases/v1.0.1.md
```

Review the printed diff, including new files, and the GitHub preview. Source and Build remain provisional. Preparation updates the production Gradle values, the About resource when the tree changes, the top changelog entry and the English Fastlane file. It never stages files. Check mode only compares. Preparation, routine checks and ordinary signing require full history. Compare local tags with the public inventory first. Only the newest record may lack a tag. A local tag freezes its record without proving publication. Reconcile missing history or stale drafts before continuing. Prepare and check reject tagged targets. Unsigned APK inspection and disposable rehearsal validate metadata, rendered files and visible tags even in shallow checkouts. The pinned verifier independently checks remote history. Aspen build 5 retains its historical notes.

Revise the record and rerun preparation to refresh the output. Local hashes live in the checkout’s Git metadata. On conflict, compare the affected section with the last reviewed rendering and reconcile edits manually. If rollback fails, inspect the recovery file printed by the helper before retrying. Review and authorize integration separately. Production stays disabled until the separate approvals below.

## Build and verify

Follow the [build guide](building.md) and [regression checklist](verification.md). Run `./gradlew :app:verifyNotices`. Review corresponding source, licenses, permissions and offline assets separately.

Run `./gradlew --offline :app:assembleRelease` with dependencies cached. On macOS, `python3 tools/sign-apks.py` checks the unsigned APKs without signing. Check the expected version in the script against Gradle before each release. The baseline flags are for the historical private upgrade rehearsal only.

## Rehearse on GitHub Actions

Use a separate, clean checkout of the signed tools commit. Before granting GitHub access, independently check `git status --porcelain --ignored`, `git rev-parse HEAD` and `git verify-commit --raw HEAD` against the approved SHA and signer. Fetch the reviewed main commit and all signed tags as objects. Never check out candidate code in this directory. Use a clean shell without candidate imports or hooks. Set `RELEASE_TOOLS_SHA`, `RELEASE_PUBLIC_KEY` and `RELEASE_SIGNER_FINGERPRINT` as described below.

After authorization, use GitHub CLI with repository read and Actions dispatch access. Create an empty private directory outside Git with mode 0700. Resume only from a directory initialized by this helper. If the manifest has been edited or replaced, preserve it separately before resuming. Run the helper from the tools checkout.

```sh
python3 -B tools/release/manage.py rehearse --revision "$REVIEWED_COMMIT" --state-dir "$STATE"
python3 -B tools/release/manage.py resume --state-dir "$STATE"
```

Check the private build inventory before confirming the tag. Wait for each pending run and resume using the same directory. Compare the unsigned SHA-256 with the summary at the reported URL before entering it. The helper verifies the protected main push, both exact dispatches and their attempts, including the unsigned step log. Review `manifest.txt` outside Git. No tag is created by the helper.

Use a GitHub CLI that lists `--allow-escape-sequences` in `gh api --help` on the coordinator and production runners. The verifier captures formatted step logs for checksum parsing. Keep raw logs out of the terminal. If the tools pin or protected main revision changes, preserve the old evidence, start with a new private state directory and repeat both approved rehearsals.

If a dispatch response is lost, inspect the request and Actions history. Only after identifying exactly one matching completed run, resume with `--reconcile RUN_ID`. Stop on ambiguity. Never blindly retry a mutation. A moved main, failed run, changed tools or expired evidence requires a new review and fresh state. Discard stale manifests. Never copy state between candidates.

**Manual fallback.** After approval to enable and run Actions, dispatch the [manual workflow](../.github/workflows/rehearse.yml) twice on protected `main`. Both runs need the same full lowercase commit SHA. The workflow requests read access to contents, disables persisted checkout credentials and has no upload or release step. A skipped job provides no evidence.

1. Choose `unsigned` and leave the digest blank. Review the successful checks, run URL, commit and universal APK SHA-256 in the job summary. No signing happens in this mode.
2. Start a new dispatch in `verify` mode with the reviewed digest from step 1. The fresh runner rebuilds and checks the APK before using disposable keys. Require a successful run and the verified package message for the same revision and digest. Record both run URLs. Repeat from step 1 if the revision changes.

After manual dispatches, run the same `rehearse` command with `--manual UNSIGNED_ID/ATTEMPT VERIFY_ID/ATTEMPT` in a fresh state directory. This verifies existing runs without dispatching. Both runners share GitHub infrastructure. A match demonstrates repeatability there. Never substitute a local APK or checksum. Stop on any mismatch and investigate the build inputs.

## Production safeguards

Before provisioning credentials, test separate build, signing and publishing jobs with disposable keys. Require manual environment approval for signing and publication. Keep candidate code out of jobs with secrets. Only the publisher has release write access.

### Stable release setup

Use the same [manual stable workflow](../.github/workflows/release.yml) and protected environments across codenames. The [first two tag objects](history/aspen-1.0.0.md) are pinned. Each later stable release requires its own record and signed format 2 manifest.

After verifying [v1.0.1](https://github.com/kalaLokia/texto/releases/tag/v1.0.1), the maintainer retired the Aspen-specific environments and variables. Leave them absent. Historical workflows require explicit activation and cannot pass that check with the old switch unset.

Keep `RELEASE_ENABLED=false` during preparation. Check for pending runs, deployments, drafts, variable overrides, external trust policies and saved dispatch paths. Review workflow identity, rulesets, allowed actions and reviewers. Review [F-Droid packaging](fdroid.md) independently of GitHub approval.

For each candidate, obtain approval to replace the previous exact tag restriction in both environments. Read back each policy and confirm that only the intended tag is allowed before creating it. Verify secret names and scopes without exposing values. Reuse the protected credentials and reviewed tools pin while they remain valid. Confirm the original signing certificate offline before provisioning credentials.

1. Set `RELEASE_TOOLS_SHA` to the full SHA of a reviewed, signed tools commit that precedes the candidate. Review all differences between that pin and the final candidate. If the pin changes, verify its signature and successful main checks before updating it with approval. Repeat both [hosted rehearsals](#rehearse-on-github-actions) against the new pin. Keep the release key out of build jobs. Only the pinned tooling checkout may run in jobs with secrets.
2. Protect main, workflow changes and release tags first. Verify the owner is the only authorized tag creator and updates and deletion are blocked. Configure `release-sign` and `release-publish` for the exact tag only. Require a manual reviewer in both, disable administrator bypass and explicitly allow self-review if operating alone. Check for other workflows that can request these environments. A workflow naming a missing environment can create one without protections. Never rely on the name alone.
3. Before provisioning real credentials, test approval, rejection, unauthorized refs, stale inputs and expired approvals in an isolated rehearsal repository using disposable secrets and synthetic artifacts. The offline tests cannot verify GitHub enforcement. For local testing, build the unsigned APK at HEAD and run `python3 -B -m unittest discover -s tools/release -v` with GnuPG, Git, JDK and Build Tools 37.0.0 available. The tests use temporary keys and a simulated publisher.
4. Only after approval, store the base64 representation of the password-protected Android keystore as `KEYSTORE_BASE64` and its password as `KEYSTORE_PASSWORD` exclusively in the signing environment. Base64 provides no encryption. The signing alias is `texto-release` and both passwords must match. Store a separate random, single-line `TRANSFER_SECRET` of at least 32 bytes in both environments for the encrypted handoff. Keep the GPG private key offline. Never print secrets, pass them as command arguments or put them in repository files.
5. Independently verify the release tag signer's armored public key and uppercase signing-key fingerprint. Configure repository variables `RELEASE_PUBLIC_KEY` and `RELEASE_SIGNER_FINGERPRINT` from that trusted record. Set `RELEASE_APPROVED_TAG` to the exact stable tag and `RELEASE_REVIEWED_SHA` to the full reviewed main commit. Keep `RELEASE_ENABLED` disabled until both environments and hosted evidence are approved. The first job checks for the literal lowercase value `true` in Bash. An unset or differently spelled value fails the run before either approval request.
6. Set `MAPPING_PUBLIC_KEY` to an armored, encryption-capable OpenPGP public key and `MAPPING_FINGERPRINT` to its independently verified 40-character uppercase primary fingerprint. Keep the matching private key offline. Test recovery with disposable keys first. The build runner needs only the public key.

### Signed tag and approvals

Complete both hosted rehearsals first. Check the digest in the unsigned summary against the verified package message yourself. The gate verifies run identity, mode, result and the digest in the verification job name. The signed manifest records the maintainer's digest review. Use the following exact field order in a plain UTF-8 file outside the repository, replacing every placeholder.

```text
repository=kalaLokia/texto
source_ref=refs/heads/main
commit=<full reviewed SHA>
channel=stable
tag=v<version>
package=xyz.kalalokia.texto
version_name=<version>
version_code=<build>
unsigned_universal_sha256=<reviewed lowercase SHA-256>
unsigned_run=<run ID>/<attempt>
verify_run=<different run ID>/<attempt>
certificate_sha256=dfb79d4e99e11855da8e50feb817a4370f980cf3a08689b997c105bb795c51d7
manifest_format=2
tools_commit=<independently approved tools SHA>
checks_run=<main push checks ID>/<attempt>
notes_sha256=<static notes digest>
```

Use UTF-8 and LF including the final newline. The static digest covers the title, two LF characters, the rendered GitHub body with tagged guide links and one LF. The publisher compares the complete body including the certificate, actual Source commit and production Build URL separately.

After separate authorization, create the annotated tag with `git tag -s "$TAG" -F "$MANIFEST" "$REVIEWED_COMMIT"` and verify it with `git verify-tag "$TAG"`. Push only that tag when authorized. The tag message becomes public. Check that Actions and the release gates are ready before pushing an immutable tag.

Verify the remote tag and main commit. Obtain separate authorization for activation, dispatch and switch-off before starting. Set `RELEASE_ENABLED=true`, verify readback and start it manually with `gh workflow run release.yml --ref "$TAG"`. A tag push alone does not start production. The unsigned APK is a workflow artifact that may be downloadable by readers. The signed APK travels encrypted to the publisher. Both APK artifacts expire after one day.

Signing and publication share one 24-hour window from the GitHub workflow run's
original creation time. Allow time for both reviews and job setup. After each
approval, the workflow checks the run age immediately before the signing or
publishing step starts. The step is blocked if the run is at least 24 hours old
or its creation time is missing, invalid or in the future. Reruns do not extend
the window. If it closes,
inspect the tag, artifacts and any draft release before deciding how to recover.

**Before signing**, download the encrypted mapping artifact for this commit and attempt. GitHub retains it for up to 30 days. Compare the SHA-256 of `mapping.zip.gpg` with the rebuild summary. In an empty private directory outside the checkout, using the offline recipient key, run the following commands.

```sh
gpg --output mapping.zip --decrypt mapping.zip.gpg
unzip mapping.zip
shasum -a 256 -c SHA256SUMS
cat release.txt
```

Match the tag, commit and unsigned APK digest in `release.txt` to the approved manifest. Retain the encrypted archive and its checksum in durable private storage. Never publish the plaintext mapping. Withhold approval if recovery or any comparison fails. Review the tools SHA, signer and checks again before approving signing.

**Before publication**, record the tag, commit, APK filename and signed SHA-256 from the signing job summary. Check the tag and commit against the approved manifest. Approve publication separately. The publisher must have write access to see drafts. Stop on any existing draft, partial upload or uncertain API response and inspect remote state before retrying. The publisher verifies the signed APK, stages a draft, compares both downloaded assets and publishes the stable release as Latest. Compare the public download with the recorded signed digest and the published checksum.

If anything fails, withhold approval and inspect the remote state. Leave tags and existing assets intact. A draft or expired artifact needs manual reconciliation. Do not blindly rerun failed jobs, move a tag or overwrite a release. Verify the public download independently after publication.

### Return production to idle

After success, failure or cancellation, set `RELEASE_ENABLED=false` and verify the repository value reads back as `false`. Disabling the switch cannot cancel a queued run. Check outstanding runs, deployments, drafts and assets. Reconcile uncertain dispatches before retrying.

After verifying the public assets and official upgrade, or reconciling a failed attempt, obtain approval to remove `RELEASE_APPROVED_TAG` and `RELEASE_REVIEWED_SHA`. Verify both are absent and production remains disabled. Retain `RELEASE_TOOLS_SHA`, trust records and both protected environments with their exact tag restrictions. Keep protections in place during recovery and use a reviewed revert if necessary.

## Optional local build comparison

Use two clean Linux x86-64 environments with different checkout paths. Verify both revisions with `git rev-parse HEAD`. Match the [tool versions](building.md#prerequisites), Gradle wrapper checksum and dependency locks. Keep signing keys outside both environments. Run the Rust tests, Clippy, JVM tests and lint in the [verification guide](verification.md).

Build debug first in one checkout and release first in the other. Run these commands separately, reversing the order in the second checkout.

```sh
./gradlew --no-watch-fs assembleDebug assembleDebugAndroidTest
./gradlew --no-watch-fs :app:assembleRelease :app:verifyNotices
```

Select only `app/build/outputs/apk/release/app-universal-release-unsigned.apk` from each checkout. Run the [comparison tool](../tools/compare-releases.py) from the repository root.

```sh
python3 tools/compare-releases.py "$FIRST_APK" "$SECOND_APK"
```

Check the manifest and version with `aapt2 dump badging`. Reject debuggable builds and device-test IDs. Verify each APK with `zipalign -c -P 16 4 "$APK"`. Compare each packaged library to its stripped release output and each generated JNI library to the matching Cargo target and profile. Check exported JNI symbols with `llvm-nm -D` and LOAD alignment with `llvm-readelf -lW`. Keep both R8 mappings private. Investigate any byte difference before signing.

## Rehearse stable packaging locally

Use Android Build Tools 37.0.0 for signing and verification alongside the build prerequisites. From a clean checkout, run the tests and release build first. Supply the full reviewed commit and unsigned universal SHA-256 from a separate build. Never derive the expected digest from the APK under test.

```sh
python3 tools/sign-apks.py
check_dir=$(mktemp -d)
python3 -m venv "$check_dir/replay-env"
"$check_dir/replay-env/bin/pip" install --require-hashes --no-deps -r tools/release/replay.txt
"$check_dir/replay-env/bin/python" tools/rehearse-release.py "$REVIEWED_COMMIT" "$REVIEWED_SHA256"
```

The rehearsal copies disposable signatures back onto the unsigned APK and checks for identical bytes. It uses temporary keys and removes the test ZIP on exit. It checks the universal APK, embedded revision, signing certificate, alignment, notes and checksum. It exercises incorrect tags, reused codes and tags, failed tests, changed digests and a different signer. The version history and test failures are simulated. Real publication requires an independently trusted signed release manifest and a live release inventory.

If any check fails, stop. Keep existing tags untouched. Compare tool versions, source revision and unsigned APK bytes, then repeat from a fresh checkout. Obtain a new review for changed inputs.

## Install or update a GitHub APK

Follow the [installation and upgrade guide](installation.md). Keep this permalink through at least two more stable releases and retain it while external links may depend on it.

## Check the signed candidate

Signing and publication require separate approval. Keep keys and passwords outside the repository. For each approved APK run `apksigner verify --verbose --print-certs "$APK"` and compare the certificate SHA-256 with the trusted previous release. Verify the package, code, native libraries and alignment. Record the APK SHA-256 with `shasum -a 256 "$APK"` and compare it again after download.

Test a clean install and an in-place upgrade on a disposable device. Check drafts, source bytes, tab order, settings and persisted file access before saving. Stop on any mismatch. Archive signed APKs, notes and checksums before cleaning the build. Keep the R8 mapping private and verify both archives independently.

### Verify signature copying

Use Build Tools 37.0.0 with `--alignment-preserved true` when signing the pre-aligned APK. The default signing step can rewrite ZIP padding. Both signing scripts preserve alignment. Check the signed file again before archiving.

For each variant, set `SIGNED_APK` to the verified candidate and `REBUILT_APK` to the matching independent unsigned build of the same revision. With apksigcopier 1.1.1 and the SDK tools on PATH, run these checks in a shell that stops on failure.

```sh
set -e
check_dir=$(mktemp -d)
zipalign -c -P 16 4 "$REBUILT_APK"
apksigcopier copy "$SIGNED_APK" "$REBUILT_APK" "$check_dir/replay.apk"
cmp "$SIGNED_APK" "$check_dir/replay.apk"
apksigner verify --verbose --print-certs "$check_dir/replay.apk"
zipalign -c -P 16 4 "$check_dir/replay.apk"
```

Stop on any discrepancy. Keep the original signed file unchanged. Repeat with an independent Linux build before claiming reproducibility across environments.

## Worldwide distribution

The intended audience is worldwide. Confirm control of `xyz.kalalokia.texto` and the production certificate in the appropriate developer console before announcing availability. Check every channel for prior version codes, including private builds. The first public beta used code 4.

[Android developer verification](https://developer.android.com/developer-verification) began rolling out on 30 September 2026 for participating stores on certified Android 8+ devices in Brazil, Indonesia, Singapore and Thailand. Recheck the rollout and installation options for each channel before launch. The [Android Developer Console guide](https://developer.android.com/developer-verification/guides/pdf-guides/adc-guide.pdf) lists a USD 25 full registration fee. Limited distribution has a device cap. Check existing registration before budgeting a new account.

## Refresh the listing icon

Use the [disposable emulator setup](verification.md#routine-checks) with the matching debug and test APKs. On API 35, export the unmasked 512 × 512 artwork from the packaged adaptive icon. Review the PNG and confirm the launcher mask and themed icon before committing.

```sh
adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e exportIcon true \
  -e class xyz.kalalokia.texto.LauncherIconTest \
  xyz.kalalokia.texto.test/androidx.test.runner.AndroidJUnitRunner
```

After the test passes, run the following from the repository root.

```sh
adb -s "${ANDROID_SERIAL:?}" exec-out run-as xyz.kalalokia.texto cat cache/listing-icon.png > fastlane/metadata/android/en-US/images/icon.png
```

## Writing release notes

The [publisher](../tools/release/publish_release.py) supplies the GitHub title and appends the certificate fingerprint, Source and Build links. The historical [Aspen body](../tools/release/aspen.md) repeats the title in an H1. Review the assembled preview so contributors see what readers will see.

| Destination | What belongs there |
| --- | --- |
| GitHub release | Let the title identify the release once. Highlight the changes that matter to someone deciding whether to update. |
| [Changelog](../CHANGELOG.md) | Keep the dated version and build history, additional changes and context that help someone trace a fix. Link to the tagged entry for details when useful. |
| [Fastlane](../fastlane/metadata/android/en-US/changelogs/5.txt) | Write a short, self-contained plain-text summary for people updating the app. Omit GitHub headings, asset instructions and build links. |
| Installation and usage guides | Keep routine download, verification, upgrade and support instructions here. Link to the guide at the release tag. |

**Standard GitHub format**

Compare with the previous public release on the same channel. Use the following order and omit any part that adds no useful information.

1. **Before updating.** Lead with any required action or material security, compatibility or data-loss warning. Say who is affected and what to do. Number steps only when order matters.
2. **Changes.** Use one sentence for a single change. For several, use one short bullet per user-visible outcome, most important first. Start bullets with consistent verbs such as “Added”, “Improved” or “Fixed”. Use second-level headings such as “What’s new” and “Fixes” only when they separate distinct groups. Skip introductions that repeat the bullets.
3. **Known issues.** Include only issues that affect the update decision. Use a bold label for one issue or bullets for several. Give a workaround when available.
4. **Links.** End with one line of useful links to tagged instructions or the full changelog. Leave the certificate and Source and Build links to the publisher.

Use ordinary language in GitHub and store notes. Replace internal phase IDs, JNI and implementation details with the effect users will notice. Skip unchanged features, internal chores and empty headings. Mention the build number only when it resolves ambiguity.

Optional body outline. Remove unused sections and replace all prompts. Use absolute links to the release tag in published notes.

```markdown
**Before updating** — <who is affected and what to do>

## What’s new
- Added <what users can now do>.
- Improved <what is noticeably better>.

## Fixes
- Fixed <visible symptom> when <condition>.

## Known issues
- **<Issue>** — <workaround>.

[Installation](<tagged installation link>) · [Full changelog](<tagged changelog link>)
```

Limit each localized Fastlane changelog to 500 Unicode characters. [Google Play](https://support.google.com/googleplay/android-developer/answer/9859348?hl=en) and [F-Droid](https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/) both document this limit. Keep the filename tied to the numeric build code.

### Example bodies

These illustrate separate updates. Preview each between the publisher’s title and generated certificate, Source and Build links.

**Single fix**

Fixed a false external-change warning when saving a large file twice.

**Several changes**

- Added a monochrome icon for themed launchers.
- Reduced the app download size by removing the optional ELK layout.

**Action required**

**Before updating** — If your diagrams use ELK, switch them to standard flowcharts. Reader no longer includes the ELK layout.

Check every claim against the reviewed changes, remove repetition, keep warnings visible and open each tagged link in the assembled preview.
