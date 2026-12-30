# F-Droid packaging

[Draft fdroiddata recipe](fdroid/xyz.kalalokia.texto.yml) for Aspen 1.0.0 (5). This is a proposal for the official repository. A GitHub release does not establish F-Droid availability.

## Listing and verification

The listing credits **kalaLokia** and uses **app@kalalokia.xyz** for public support. The categories are **Note** and **Text Editor**. The source, issue tracker and changelog link to GitHub.

The updated [Fastlane description](../fastlane/metadata/android/en-US/full_description.txt) explains local processing, cloud providers and optional storage access. It was written after the build 5 tag. Check which description appears in the listing preview. Keep the published tag immutable.

## Submission timing

Texto became public on 21 November 2026. Under F-Droid’s [quality criteria](https://f-droid.org/en/docs/Inclusion_Policy/#quality-control), review eligibility on 21 May 2027 if development has remained active in public. For an earlier submission, document a qualifying exception such as actual users. Download counts include verification traffic and do not establish independent use. Recheck the policy and the latest stable version before submitting.

The recipe pins the verified [stable commit](https://github.com/kalaLokia/texto/commit/521416d8c885a612d89f9f975709019a35974774). On 30 December 2026, a local Linux x86-64 rebuild from a fresh checkout matched the unsigned GitHub APK byte for byte. Copying the production signature with apksigcopier 1.1.1 reproduced the [published APK](https://github.com/kalaLokia/texto/releases/tag/v1.0.0) exactly. The certificate, version, revision, native library architectures and 16 KiB alignment passed verification.

| Artifact | SHA-256 |
| --- | --- |
| Unsigned universal APK | `3374496b7742afcc55949cd8d7ce2380e772cc4d972779f949293729b3092f8a` |
| Signed universal APK | `21f8cb8c328c8da652934e99bab33f3987d40c5ee7b8c8ce9f95ce5a64b85a49` |

The test ran the recipe commands in `registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` at digest `sha256:dee12d536b891127ee984a699ce6542486f652b740f9f8ed56a9fa5b9c8a2bf2`. It used the image’s SDK environment and Gradle launcher, OpenJDK 21, Gradle 9.3.1, Android platform 35 and Build Tools 35.0.0. The host Rust build required GCC and libc development headers. The full fdroiddata pipeline and repository review are still pending.

## Distribution and updates

Use [developer-signed reproducible builds](https://f-droid.org/docs/Reproducible_Builds/). The recipe pins Texto’s certificate and requests the universal GitHub APK. If rebuilding and copying the signature fails, stop and investigate. Do not remove the certificate pin or substitute a different signing key. Users upgrading from the GitHub beta need the same package, signing identity and a higher build code.

## Before submitting

1. Review the [inclusion policy](https://f-droid.org/docs/Inclusion_Policy/) and [submission guide](https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/). Check existing requests for `xyz.kalalokia.texto`. Review the GPL license, [third-party notices](credits.md), offline Mermaid [source and rebuild steps](building.md#rebuilding-offline-diagrams), fonts, Gradle dependencies and locked Rust crates. Supply source provenance for bundled assets. Never suppress scanner findings to force acceptance.
2. Verify the signed stable tag in a fresh clone against the published commit. Check that the recipe pins that exact commit. The old private build 2 is unrelated. Confirm the GitHub release is public and its APK matches the signing summary. Keep automatic updates disabled until the Gradle version expressions and stable tag filtering are tested.
3. Copy the recipe to `metadata/xyz.kalalokia.texto.yml` in an up-to-date fdroiddata checkout. Follow the [metadata reference](https://f-droid.org/docs/Build_Metadata_Reference/). Use the existing Fastlane English description, icon, phone screenshots and build 5 changelog. Check the listing preview.
4. In the F-Droid build environment, run the following checks. Review the source scan, dependencies and build log. The Rust registry path is deliberate. Compiled libraries can contain Cargo source paths. Match the Linux architecture, Gradle, NDK, Rust and cargo-ndk versions. GitHub used JDK 17 and the local F-Droid image used JDK 21. Keep Git revision metadata intact.

```sh
fdroid rewritemeta --list xyz.kalalokia.texto
fdroid lint xyz.kalalokia.texto
fdroid scanner -e xyz.kalalokia.texto:5
fdroid build --server --test xyz.kalalokia.texto:5
```

5. Compare the independent universal APK with the GitHub build using the [signature copying checks](releasing.md#verify-signature-copying). A disposable signing rehearsal alone cannot demonstrate F-Droid reproducibility. If the bytes differ, inspect the native libraries, embedded revision, ZIP layout and signing blocks. Document any remaining differences before requesting review.
6. After approval, submit the tested recipe to fdroiddata for review. Track listing acceptance separately. Verify the F-Droid APK and an in-place upgrade on a disposable device before recommending cross-channel updates.
