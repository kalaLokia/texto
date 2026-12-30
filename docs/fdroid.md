# F-Droid packaging

[Draft fdroiddata recipe](fdroid/xyz.kalalokia.texto.yml) for Aspen 1.0.0 (5). This is a proposal for the official repository. A GitHub release does not establish F-Droid availability.

## Distribution and updates

Use [developer-signed reproducible builds](https://f-droid.org/docs/Reproducible_Builds/). The recipe pins Texto’s certificate and requests the universal GitHub APK. If rebuilding and copying the signature fails, stop and investigate. Do not remove the certificate pin or substitute a different signing key. Users upgrading from the GitHub beta need the same package, signing identity and a higher build code.

## Before submitting

1. Review the [inclusion policy](https://f-droid.org/docs/Inclusion_Policy/) and [submission guide](https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/). Check existing requests for `xyz.kalalokia.texto`. Review the GPL license, [third-party notices](credits.md), offline Mermaid [source and rebuild steps](building.md#rebuilding-offline-diagrams), fonts, Gradle dependencies and locked Rust crates. Supply source provenance for bundled assets. Never suppress scanner findings to force acceptance.
2. Verify the signed stable tag in a fresh clone against the published commit. Replace the recipe’s tag with the full verified commit in fdroiddata. The old private build 2 is unrelated. Confirm the GitHub release is public and its APK matches the signing summary. Keep automatic updates disabled until the Gradle version expressions and stable tag filtering are tested.
3. Copy the recipe to `metadata/xyz.kalalokia.texto.yml` in an up-to-date fdroiddata checkout. Follow the [metadata reference](https://f-droid.org/docs/Build_Metadata_Reference/). Use the existing Fastlane English description, icon, phone screenshots and build 5 changelog. Check the listing preview.
4. In the F-Droid build environment, run the following checks. Review the source scan, dependencies and build log. The Rust registry path is deliberate. Compiled libraries can contain Cargo source paths. Match GitHub’s Linux x86-64 runner, JDK 17, NDK, Rust and cargo-ndk versions. Keep Git revision metadata intact.

```sh
fdroid rewritemeta --list xyz.kalalokia.texto
fdroid lint xyz.kalalokia.texto
fdroid scanner -e xyz.kalalokia.texto:5
fdroid build --server --test xyz.kalalokia.texto:5
```

5. Compare the independent universal APK with the GitHub build using the [signature copying checks](releasing.md#verify-signature-copying). A disposable signing rehearsal alone cannot demonstrate F-Droid reproducibility. If the bytes differ, inspect the native libraries, embedded revision, ZIP layout and signing blocks. Document any remaining differences before requesting review.
6. After approval, submit the tested recipe to fdroiddata for review. Track listing acceptance separately. Verify the F-Droid APK and an in-place upgrade on a disposable device before recommending cross-channel updates.
