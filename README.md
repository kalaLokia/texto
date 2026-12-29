# Texto

Texto is an offline plain-text editor for Android. Use it to jot down a note, search a large log or read Markdown with diagrams. The controls sit close to your thumb, so you can switch tabs, find a match and jump back without leaving the document.

**Android 8.0 or later · ARM64 or x86-64.** No public download is available yet. To build Texto from source, follow the [build guide](docs/building.md).

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="31%" alt="Finding warnings in a weather log">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="31%" alt="Editing a weekend checklist with the keyboard open">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="31%" alt="Reading a Markdown route diagram offline">
</p>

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

See [privacy](docs/privacy.md), [contributing](CONTRIBUTING.md), [security reporting](SECURITY.md) and the [changelog](CHANGELOG.md).

## AI collaboration

Texto was co-developed with AI throughout the project. [Claude, Antigravity and Codex](docs/credits.md) assisted development, and kalaLokia reviews changes and approves releases.

## Licensing

Texto’s own code is licensed under [GPL-3.0-only](LICENSE). [Third-party notices](app/src/main/assets/notices.json) are also available offline in **Settings → About**.
