# Contributor tools

Run from the repository root with Python 3. See [build prerequisites](../docs/building.md#prerequisites).

| Task | Helper | Requirements and effects |
| --- | --- | --- |
| [Routine checks](../docs/verification.md#routine-checks) | check.py, test_check.py | Link and metadata checks run offline. Full builds populate caches and outputs. Release tests use disposable keys. |
| [Offline diagrams](../docs/building.md#rebuilding-offline-diagrams) | prepare-mermaid.py, mermaid-no-elk.patch | Pinned Node tools and bundle inputs. Rewrites generated JavaScript. |
| [Phone checks](../docs/verification.md#physical-device-checklist) | device-fixtures.py, device-capture.py | Synthetic files consume disk. Capture uses ADB and can record visible private data. Use only authorized isolated devices. |
| [Compare unsigned builds](../docs/releasing.md#optional-local-build-comparison) | compare-releases.py | Local APK sets and build tools. Reads artifacts for differences. |
| [Stable record preparation](../docs/releasing.md#prepare-a-stable-record) | release/manage.py | Python 3.10+ and full Git history with published tags. Only the newest record may be untagged. Local prepare and read-only check modes. |
| [Guided rehearsals](../docs/releasing.md#rehearse-on-github-actions) | release/manage.py rehearse, resume | POSIX file locking, Git, GnuPG and authenticated GitHub CLI. Use a clean approved tools checkout. Can dispatch two unsigned or disposable workflows after confirmation. |
| [Local packaging](../docs/releasing.md#rehearse-stable-packaging-locally) | rehearse-release.py | JDK and SDK tools. Creates disposable signed packages. |
| [Release controls](../docs/releasing.md#production-safeguards) | sign-apks.py, release/ | Default local APK check on macOS is unsigned. Signing can access the production keychain. Historical baseline selects private build 1. Exclude both modes from routine work. The manual [stable workflow](../.github/workflows/release.yml) uses separate release-sign and release-publish approvals. Confirm RELEASE_ENABLED is false after every attempt. |

The change selector always checks documentation and production metadata. Rust and JNI also select Android. App and Gradle changes select Android, release records and scripts select unsigned packaging and simulated publication tests. Mixed changes combine selections. Shared configuration and unknown paths run everything.
