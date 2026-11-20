# Texto — Environment Setup

> Development environment for the Texto project. Last verified: 2026-11-20.

## System Overview

| Component | Version | Status |
|-----------|---------|--------|
| macOS | Apple Silicon | ✅ |
| Android Studio | Latest | ✅ Installed at `/Applications/Android Studio.app` |
| Android SDK | Platforms 31–37 | ✅ at `~/Library/Android/sdk` |
| NDK | 28.2.13676358 | ✅ at `~/Library/Android/sdk/ndk/28.2.13676358` |
| Build tools | 35.0.0 – 37.0.0 | ✅ |
| JDK | OpenJDK 25.0.4 (AS JBR) | ✅ at AS bundled JBR |
| Emulator | 37.2.13 | ✅ |
| ADB | 1.0.41 | ✅ |
| Rust | 1.100.0 | ✅ Installed via rustup |
| Cargo | 1.100.0 | ✅ |
| cargo-ndk | 4.1.2 | ✅ |
| Rust target: aarch64-linux-android | — | ✅ ARM64 devices (release) |
| Rust target: x86_64-linux-android | — | ✅ x86_64 emulator (debug) |
| Git | 2.54.0 | ✅ GPG signing enabled |
| AVDs | Pixel_9_Pro, Pixel_9a, Pixel_9a_GAPI | ✅ |

## Environment Variables

The following have been added to `~/.zshrc`:

```bash
# Android & Rust development (added for Texto project)
export ANDROID_HOME="$HOME/Library/Android/sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$JAVA_HOME/bin:$PATH"
. "$HOME/.cargo/env"
```

After editing `.zshrc`, reload with:
```bash
source ~/.zshrc
```

## Rust Setup Details

### Installation
Rust was installed via `rustup` with stable toolchain:
```bash
curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh
```

### Android targets
```bash
rustup target add aarch64-linux-android    # ARM64 devices (release builds)
rustup target add x86_64-linux-android     # x86_64 emulator (debug builds)
```

### cargo-ndk
```bash
cargo install cargo-ndk
```

### Verification
```bash
rustc --version          # rustc 1.100.0
cargo --version          # cargo 1.100.0
cargo ndk --version      # cargo-ndk 4.1.2
rustup target list --installed
# aarch64-apple-darwin
# aarch64-linux-android
# x86_64-linux-android
```

> [!IMPORTANT]
> **Rust 1.100.0 uses the new unsafe attributes syntax.** JNI exports must use `#[unsafe(no_mangle)]` instead of the old `#[no_mangle]`. The old syntax produces a compiler error.

## Building the Rust Core for Android

```bash
cd core-rs/

# Run unit tests (no Android needed)
cargo test

# Build for emulator (debug)
cargo ndk -t x86_64 -o ../app/src/main/jniLibs build

# Build for device (release, arm64 only)
cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release
```

## Emulators

| AVD Name | Use case |
|----------|----------|
| `Pixel_9_Pro` | Main development device |
| `Pixel_9a` | Smaller screen testing |
| `Pixel_9a_GAPI` | With Google APIs |

Start an emulator:
```bash
emulator -avd Pixel_9a &
```

List running devices:
```bash
adb devices
```

> [!CAUTION]
> **Never deploy to or interact with a connected physical device.** Use emulators only. If a user's phone appears in `adb devices`, ignore it completely.

## Verification Script

Run this to verify the full environment:

```bash
source ~/.zshrc

echo "Rust:       $(rustc --version)"
echo "Cargo:      $(cargo --version)"
echo "cargo-ndk:  $(cargo ndk --version)"
echo "Targets:    $(rustup target list --installed | tr '\n' ' ')"
echo "ANDROID_HOME: $ANDROID_HOME"
echo "NDK:        $([ -d "$ANDROID_NDK_HOME" ] && echo 'OK' || echo 'MISSING')"
echo "Java:       $(java -version 2>&1 | head -1)"
echo "ADB:        $(adb --version | head -1)"
echo "Emulator:   $(emulator -version 2>&1 | head -1)"
echo "AVDs:       $(emulator -list-avds 2>&1 | tr '\n' ', ')"
echo "Git:        $(git --version)"
echo "GPG sign:   $(git config commit.gpgsign)"
```

## Troubleshooting

### `cargo ndk` can't find NDK
Ensure `ANDROID_NDK_HOME` is set:
```bash
export ANDROID_NDK_HOME="$HOME/Library/Android/sdk/ndk/28.2.13676358"
```

### Gradle can't find JDK
Point `JAVA_HOME` to Android Studio's bundled JBR:
```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```

### `#[no_mangle]` compilation error
Rust 1.100+ requires the new syntax:
```rust
// ❌ Old (compilation error)
#[no_mangle]
pub extern "C" fn hello() -> i32 { 42 }

// ✅ New (Rust 1.100+)
#[unsafe(no_mangle)]
pub extern "C" fn hello() -> i32 { 42 }
```

### Emulator won't start
Check hardware acceleration:
```bash
sysctl kern.hv_support  # should return 1
```

### Environment variables not loading
Ensure `~/.zshrc` is sourced. New terminal windows load it automatically. For current session:
```bash
source ~/.zshrc
```
