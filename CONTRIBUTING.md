# Contributing to Texto

For a bug, include the Texto version and build number from **Settings → About**, Android version, device type, input method and steps to reproduce. Describe the expected and actual result. Use a small synthetic example with the same encoding and line endings. For data loss, preserve the original and stop testing on it. Follow [security reporting](SECURITY.md) for sensitive cases.

For a feature, explain the task, the current limitation and how the change would work with one hand, offline and with the keyboard open.

## Preparing a change

1. Read [the architecture guide](docs/architecture.md) and [project workflow](AGENTS.md).
2. Follow the [build guide](docs/building.md). Keep changes focused and explain any new dependency or permission. Preserve explicit saves, recovery, read-only behavior and offline operation.
3. Run the relevant [checks](docs/verification.md). Use synthetic files and a disposable emulator. Instrumentation clears private drafts.
4. Include test results, known gaps and sanitized screenshots for UI changes. Keep keys, local settings, generated APKs and private logs out of Git.

Submit only work you have the right to contribute under [GPL-3.0-only](LICENSE). Identify third-party material and include its license, source and attribution.

Use the [handoff checklist](.github/pull_request_template.md) in the PR or chat. Compare [benchmark results](docs/performance.md) under matching conditions. Follow the [release conventions](docs/releasing.md) for release work.
