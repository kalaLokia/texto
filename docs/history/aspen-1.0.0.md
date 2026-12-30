# Aspen 1.0.0 release record

Aspen 1.0.0 uses build 5. Codes 1–3 are retired and code 4 belongs to the published beta. Confirm no other channel has used build 5. Preserve the existing beta release and tag. The gate requires that beta at its reviewed commit and exactly one additional tag, `v1.0.0`, targeting protected main. Future releases must update this inventory, version constants, release notes, tests, dispatch filter and environment policies together.

The archived private build 2 once used the same tag name. Check `git ls-remote --tags origin` before fetching. Preserve any stale local tag in a private bundle and use a fresh checkout to verify the new tag. Never force-update a published tag. Keep the old private APK archive separate from build 5.

## Aspen stable upgrade

Use the published [0.1.0 beta](https://github.com/kalaLokia/texto/releases/tag/v0.1.0) as the upgrade baseline. Verify its checksum and certificate first. On a disposable emulator, open a synthetic CRLF file through the system picker, make an unsaved edit in another tab and change word wrap. Record the tab order, active tab, source hash and persisted permission. Background the app before installing the signed build 5 with `adb -s "$ANDROID_SERIAL" install -r "$APK"`. Check the same state after reopening and after a cold start. Confirm the source bytes are unchanged and About shows 1.0.0 (5) without a Beta badge.

Also test a fresh install on a disposable emulator. Keep the signed install separate from instrumentation. Before production signing, rehearse the upgrade with both APKs signed by the same disposable key. Record this separately from production certificate verification.

## Recorded coverage

On 29 December 2026 the signed 1.0.0 build 2 passed the Pixel 9a upgrade check. Verify later builds independently. End-to-end Google device transfer, x86_64 runtime and an additional spoken Find pass remain open.


The recorded pass was private build 2. The beta upgrade above is a procedure only.
