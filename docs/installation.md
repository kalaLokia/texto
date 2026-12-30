# Install or update a GitHub APK

Choose the [latest stable release](https://github.com/kalaLokia/texto/releases/latest). Set `APK` to the downloaded file path.

Use this procedure when a signed release is available. Select a single APK for Android 8 or later. The universal APK includes ARM64 and x86-64. Check the release notes for version, build number, known issues and update compatibility.

1. Download the APK and checksum list from the intended release. Compare the exact filename and SHA-256. On macOS run `shasum -a 256 "$APK"`. On Linux run `sha256sum "$APK"`.
2. With Android SDK Build Tools available, run `apksigner verify --verbose --print-certs "$APK"`. Expect a single signer and compare the certificate SHA-256 with the trusted installed release. The public beta and stable certificate fingerprint is `dfb79d4e99e11855da8e50feb817a4370f980cf3a08689b997c105bb795c51d7`. Stop if the signature, fingerprint or checksum differs.
3. Save important edits and keep independent copies. Open the verified APK on the device and follow Android’s prompts. For a test device with ADB, confirm the serial and use `adb -s "$ANDROID_SERIAL" install -r "$APK"`. An existing Texto installation should update in place. If Android reports a signature mismatch or downgrade, stop. Uninstalling can erase drafts and settings.
4. Check **Settings → About** for the expected version and build. Reopen a synthetic document and check the text, cursor position and settings. A beta shares data with stable releases. Wait for a compatible higher-code build to switch back.
