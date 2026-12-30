<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="88" alt="">
</p>

<h1 align="center">Texto</h1>

<p align="center">A lightweight, offline text editor for Android.</p>

<p align="center">
  <a href="CHANGELOG.md"><img src="https://img.shields.io/badge/Aspen-1.0.0-blue" alt="Aspen 1.0.0"></a>
  <a href="https://github.com/kalaLokia/texto/releases"><img src="https://img.shields.io/github/v/release/kalaLokia/texto?include_prereleases&amp;label=Published" alt="Latest published version including prereleases"></a>
  <a href="https://github.com/kalaLokia/texto/releases"><img src="https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2FkalaLokia%2Ftexto%2Fapk-downloads%2Fapk-downloads.json" alt="APK downloads across all releases"></a>
  <img src="https://img.shields.io/badge/Android-8%2B-3DDC84?logo=android&amp;logoColor=white" alt="Android 8+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0--only-blue" alt="License: GPL-3.0-only"></a>
  <a href="https://github.com/kalaLokia/texto/actions/workflows/rehearse.yml"><img src="https://img.shields.io/github/actions/workflow/status/kalaLokia/texto/rehearse.yml?branch=main&amp;label=Build" alt="Latest rehearsal build on main"></a>
</p>

<p align="center">
  <a href="#install">Install</a> ·
  <a href="docs/usage.md">User guide</a> ·
  <a href="CHANGELOG.md">Changelog</a> ·
  <a href="https://github.com/kalaLokia/texto/tags">Tags</a>
</p>

Jot down a note, search a large log or read Markdown with diagrams. The controls sit close to your thumb, so you can switch tabs, find a match and jump back without leaving the document.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="31%" alt="Finding warnings in a weather log">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="31%" alt="Editing a weekend checklist with the keyboard open">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="31%" alt="Reading a Markdown route diagram offline">
</p>

## Install

Download the universal APK and `SHA256SUMS` from [GitHub Releases](https://github.com/kalaLokia/texto/releases). Follow the [signature and checksum checks](docs/releasing.md#install-or-update-a-github-apk) before installing. Texto supports Android 8.0 and newer on ARM64 and x86-64.

**[Aspen 1.0.0 (build 5)](https://github.com/kalaLokia/texto/releases/tag/v1.0.0)** is the first stable release. [0.1.0 (build 4)](https://github.com/kalaLokia/texto/releases/tag/v0.1.0) is the public beta. To upgrade, save important edits and install the newer APK over the existing app. Uninstalling can erase drafts and settings.

For development, see the [build guide](docs/building.md). The [F-Droid packaging notes](docs/fdroid.md) describe the proposed distribution path.

## Open and edit files

Files opened from a file manager, the share sheet or the `texto` terminal command start in **View** mode. Tap the mode icon to edit a writable file. If you see a lock, tap it for details and help saving a copy.

- Switch between tabs without losing your selection or reading position. Hold a line number to bookmark it.
- Search within a selection or across the file. Preview the scope, count and examples before replacing all matches. Undo the entire replacement in one step.
- Customize the extra keyboard rows, turn on automatic indentation or use a hardware keyboard.
- Choose **Read as Markdown** to browse headings, copy code and zoom into offline Mermaid diagrams. Reader includes unsaved changes and accepts documents up to 5 MiB.

## Saving and recovery

Only an explicit save updates your source file. Texto keeps recovery drafts separately in private app storage. After an interruption, it can restore the last successfully stored draft. Your latest keystrokes may still be pending, so save important changes before closing a document.

## Help and development

Open **Settings → Advanced → Tips and gestures** for offline help. The [user guide](docs/usage.md) covers shortcuts, terminal setup, encoding and line endings. When reporting an issue, include the version from **Settings → About**, Android version and steps using sample text. Keep personal documents private.

Developers can explore the [editor architecture](docs/architecture.md), [verification guide](docs/verification.md), [performance measurements](docs/performance.md) and [release checks](docs/releasing.md).

See [privacy](docs/privacy.md), [contributing](CONTRIBUTING.md) and [security reporting](SECURITY.md).

## AI collaboration

Texto was co-developed with AI throughout the project. [Claude, Antigravity and Codex](docs/credits.md) assisted development, and kalaLokia reviews changes and approves releases.

## Licensing

Texto’s own code is licensed under [GPL-3.0-only](LICENSE). [Third-party notices](app/src/main/assets/notices.json) are also available offline in **Settings → About**.
