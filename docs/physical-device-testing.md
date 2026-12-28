# Texto phone testing

Use the isolated **Texto Device Test** app for manual and performance checks. Its ID is `xyz.kalalokia.texto.device`. It uses release shrinking, optimized Rust, the local Android debug signing key, disabled backup and shell profiling. It is separate from Texto’s normal preferences and drafts. Both apps can still open the same shared files. Use disposable copies only, avoid setting a default handler and never install the instrumentation runner on a personal phone. The runner can clear private drafts.

## Prepare once

Run from the project root or the extracted kit with Python 3 and ADB. The kit includes a signed ARM64 APK and the fixtures. Skip the first two commands when using it. Building from source also requires the [build prerequisites](../README.md#prerequisites). Leave at least 1 GB free for inputs, copies, recovery and traces. Use a test account for remote files. Keep the device unlocked and select a specific serial.

```sh
./gradlew --offline :app:assembleDevice
python3 tools/device-fixtures.py build/phone/fixtures
(cd build/phone/fixtures && shasum -a 256 -c SHA256SUMS)
adb devices -l
```

Skip generation if the folder already exists and its checksums pass. The generator refuses an existing directory. The 15 files total about 179 MiB. Use the universal APK for an x86_64 emulator or an ARM64 phone if you do not need the smaller split. Check the device list before installing. Keep the same signing key for updates.

```sh
export ANDROID_SERIAL='replace-with-test-serial'
adb -s "$ANDROID_SERIAL" shell getprop ro.product.cpu.abilist
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/device/app-arm64-v8a-device.apk
folder="/sdcard/Download/Texto-$(date +%Y%m%d-%H%M%S)"
adb -s "$ANDROID_SERIAL" shell mkdir "$folder" &&
  adb -s "$ANDROID_SERIAL" push build/phone/fixtures/. "$folder/"
```

If the Downloads picker misses files after the push, ask Android to index the generated files, then reopen the picker.

```sh
for file in build/phone/fixtures/*; do
  adb -s "$ANDROID_SERIAL" shell am broadcast --user 0 \
    -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d "file:///storage/emulated/0/Download/${folder##*/}/${file##*/}"
done
```

Open files through the Android picker. No all-files grant is needed for these tests. A file named `readonly.txt` is only a sample. To exercise write protection use an actual read-only provider grant. Never grant access to personal files for this exercise.

## Capture a comparable run

Record the APK hash, Android build, phone model, RAM, keyboard and WebView versions, display scale, refresh mode, battery saver state and temperature. Use the same device, brightness and power conditions for comparisons. Let it cool between runs. Use an idle blank draft for startup, with the device awake. The startup command force-stops only the device-test package before each launch. Allow published drafts to finish first.

```sh
python3 tools/device-capture.py "$ANDROID_SERIAL" startup build/phone/cold
python3 tools/device-capture.py "$ANDROID_SERIAL" capture build/phone/scroll60
python3 tools/device-capture.py "$ANDROID_SERIAL" capture build/phone/scroll120
```

Use a fresh output folder per scenario. Startup reports Android's `am start -W` TotalTime for five process starts, excluding any guarantee that a document is already drawn. For scrolling, warm up once. Open the same log, return to the same passage, dismiss the keyboard, then press Enter at each prompt. Perform the same sequence of flings during each ten-second capture. Repeat with wrap, highlighting and a pending draft. Keep all five passes. Use `--runs 1 --seconds 5` for a quick recording check.

Each pass records display information, app memory and the recent gfxinfo frame buffer. Its app-frame summary excludes flagged frames and incomplete timestamps. It cannot measure touch-to-display latency or replace a presentation trace. On Android 10+ the script requests Perfetto, adding FrameTimeline on Android 12+. Confirm the trace includes actual app frames and the intended refresh rate. Dynamic refresh may drop below the configured maximum. For a 60 Hz panel a frame takes 16.67 ms, for 120 Hz it takes 8.33 ms. Compare presented deadlines, missed frames, p95 and worst stalls per pass. Keep traces private because they can contain system activity and process names. Do not infer a hardware pass from emulator results.

## Session checklist

| ID | Exercise | Evidence to record |
| --- | --- | --- |
| D1–D2 | Five cold starts, then five opens each of 1, 10, 50 and 100 MB from local storage | Record median and range. Aim for under 500 ms startup and under one second to the first matching document frame. Measure file selection to visible text separately from startup. |
| D3–D4 | Scroll the 500,000-line log, wrapped CSV and one-line JSON at each supported rate | Keep traces, check blank frames, scrubber, Back edges, jumps and pinch. |
| D5 | Gboard correction, emoji, composing text, smart lists and pairs, extra keys, Bluetooth shortcuts if available | Verify cursor and Undo, tap latency, keyboard shown and hidden, portrait and landscape. Repeat with a second IME if available. |
| D6–D7 | Search TEXTOTARGET in 100MB.log, scope a search, replace all, undo once and switch highlighting while scrolling | Expect 100 full-file hits. No stale results, text loss or input freeze. |
| D8–D10 | Cycle five tabs and Reader 20 times, then idle and use the app for 30 minutes | Compare memory before, after and idle. Record keyboard responsiveness, battery and thermal changes. Check the small diagram offline and compare article.md with long.md. |
| D11–D15 | Downloads and authorized cloud provider, offline save, revoked write access, external changes and Save a copy | Compare bytes and dirty state. Cancel and retry a conflict. Verify previous bytes survive failure, including mixed endings, UTF-16 and Windows-1252. |
| D16–D18 | Edit a copy, wait for the private recovery timestamp, then test force-stop, reboot and background eviction separately | Verify last published text, tab order, active position and unchanged source. Do not expect unpublished keystrokes after process death. |
| D19–D20 | Open synthetic shares, email attachments and removable storage when available | Verify View mode, read-only restrictions, missing media handling and retry. |
| Accessibility | TalkBack, 200% text, contrast, cutouts, split screen and one-handed gestures | Listen for the selected format, syntax and resize labels. Check focus order, clipping, selection handles and floating toolbar dismissal during rapid exit. |

Mark unavailable hardware or providers as untested. Stop and preserve the failing copies on any text loss, unexpected write, crash or ANR. Keep measurements and the exact reproduction sequence together. The [regression guide](verification.md) has additional cases. Remove only the synthetic folder and isolated app when finished, after preserving results.

## P7.1 spoken accessibility and selection toolbar

Use a synthetic draft in Texto Device Test. Include repeated words for Find, a
line containing an emoji, and enough text to select more than one word.

1. With TalkBack on, navigate the editor controls by swiping. Open Document
   format and Syntax. Listen for the current choice and its selected state.
   Search for a repeated word, open the match count, then check that TalkBack
   announces **Expand results** and **Shrink results** in the corresponding
   states. Check that Back returns focus to a useful control. Record any
   missing or ambiguous announcement and the device's TalkBack version.
2. Restore the original TalkBack setting for the toolbar pass. With Gboard
   shown, select a word to open the floating toolbar. Type a character and
   verify that the toolbar dismisses, the selection is replaced once, and Undo
   restores the text. Repeat with the keyboard hidden. Select again and leave
   the editor quickly with Back, then reopen the draft. Check for a lingering
   toolbar, lost edits or a blocked selection. Repeat several times in each
   keyboard state.
3. Inspect logs from the test window for the isolated app. Record visible
   failures separately from `WindowLeaked` diagnostics. Match any diagnostic
   to the preceding interaction and check whether the stack starts at Android's
   `LocalFloatingToolbarPopup` or `RemoteFloatingToolbarPopup`.
