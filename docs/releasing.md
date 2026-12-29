# Release checks

Start with a clean checkout of the reviewed commit. Record the commit, application ID, version name, code and expected signing certificate. Use a fresh code higher than every previous build. Keep existing tags immutable.

## Build and verify

Follow the [build guide](building.md) and [regression checklist](verification.md). Run `./gradlew :app:verifyNotices`. Review corresponding source, licenses, permissions and offline assets separately.

Run `./gradlew --offline :app:assembleRelease` with dependencies cached. On macOS, `python3 tools/sign-apks.py` checks the unsigned APKs without signing. Check the expected version in the script against Gradle before each release. The baseline flags are for the historical private upgrade rehearsal only.

## Compare two unsigned builds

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

## Check the signed candidate

Signing and publication require separate approval. Keep keys and passwords outside the repository. For each approved APK run `apksigner verify --verbose --print-certs "$APK"` and compare the certificate SHA-256 with the trusted previous release. Verify the package, code, native libraries and alignment. Record the APK SHA-256 with `shasum -a 256 "$APK"` and compare it again after download.

Test a clean install and an in-place upgrade on a disposable device. Check drafts, source bytes, tab order, settings and persisted file access before saving. Stop on any mismatch. Archive signed APKs, notes and checksums before cleaning the build. Keep the R8 mapping private and verify both archives independently.

## Worldwide distribution

The intended audience is worldwide. Confirm control of `xyz.kalalokia.texto` and the production certificate in the appropriate developer console before announcing availability. Check every channel for prior version codes, including private builds. Codes 1 and 2 are already used.

[Android developer verification](https://developer.android.com/developer-verification) began rolling out on 30 September 2026 for participating stores on certified Android 8+ devices in Brazil, Indonesia, Singapore and Thailand. Recheck the rollout and installation options for each channel before launch. The [Android Developer Console guide](https://developer.android.com/developer-verification/guides/pdf-guides/adc-guide.pdf) lists a USD 25 full registration fee. Limited distribution has a device cap. Check existing registration before budgeting a new account.
