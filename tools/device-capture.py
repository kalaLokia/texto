"""Record local measurements for the isolated Texto Device Test installation."""
import argparse
import csv
import math
import json
from pathlib import Path
import statistics
import subprocess
import time
import uuid

PACKAGE = "xyz.kalalokia.texto.device"
ACTIVITY = PACKAGE + "/xyz.kalalokia.texto.ui.MainActivity"


def trace_config(api, seconds):
    timeline = ('data_sources { config { name: "android.surfaceflinger.frametimeline" } }'
                if api >= 31 else "")
    return f"""
buffers {{ size_kb: 32768 fill_policy: RING_BUFFER }}
duration_ms: {seconds * 1000}
data_sources {{
  config {{
    name: "linux.ftrace"
    ftrace_config {{
      ftrace_events: "sched/sched_switch"
      ftrace_events: "sched/sched_waking"
      atrace_categories: "gfx"
      atrace_categories: "view"
      atrace_categories: "input"
      atrace_categories: "wm"
      atrace_apps: "{PACKAGE}"
    }}
  }}
}}
{timeline}
"""


def frame_summary(raw):
    """Summarize the gfxinfo ring buffer. Presentation timing requires a system trace."""
    durations = []
    columns = {}
    for row in csv.reader(raw.splitlines()):
        if not row or row[0] == "---PROFILEDATA---":
            columns = {}
        elif row[0] == "Flags":
            columns = {key: i for i, key in enumerate(row)}
        elif columns and row[0] == "0":
            try:
                start = int(row[columns["IntendedVsync"]])
                end = int(row[columns["FrameCompleted"]])
            except (IndexError, KeyError, ValueError):
                continue
            if 0 < start < end < 2**63 - 1:
                durations.append((end - start) / 1_000_000)
    if not durations:
        return {"frames": 0}
    durations.sort()
    return {"frames": len(durations), "medianMs": statistics.median(durations),
            "p95Ms": durations[math.ceil(len(durations) * .95) - 1], "maxMs": durations[-1]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="Explicit adb serial")
    parser.add_argument("mode", choices=["capture", "startup"])
    parser.add_argument("output", type=Path, help="New directory, one per scenario")
    parser.add_argument("--seconds", type=int, default=10, choices=range(5, 31))
    parser.add_argument("--runs", type=int, default=5, choices=range(1, 11))
    args = parser.parse_args()

    def adb(*command, data=None):
        return subprocess.check_output(["adb", "-s", args.serial, *command], input=data,
                                       timeout=90).decode(errors="replace").strip()

    def shell(*command):
        return adb("shell", *command)

    if not shell("pm", "path", PACKAGE).startswith("package:"):
        raise SystemExit("Install Texto Device Test first.")
    out = args.output
    out.mkdir(parents=True, exist_ok=False)
    api = int(shell("getprop", "ro.build.version.sdk"))
    meta = {"api": api, "model": shell("getprop", "ro.product.model"),
            "build": shell("getprop", "ro.build.fingerprint"), "mode": args.mode,
            "runs": args.runs, "seconds": args.seconds, "package": PACKAGE}
    package = shell("dumpsys", "package", PACKAGE)
    meta["version"] = next((line.strip() for line in package.splitlines()
                            if "versionName=" in line), "unknown")
    (out / "device.json").write_text(json.dumps(meta, indent=2))

    def snapshot(folder, name):
        (folder / f"{name}.txt").write_text(shell("dumpsys", "meminfo", PACKAGE))

    times = []
    for index in range(1, args.runs + 1):
        folder = out / str(index)
        folder.mkdir()
        if args.mode == "startup":
            # Only the isolated package can be force-stopped. Use a clean, idle test draft.
            shell("am", "force-stop", PACKAGE)
            result = shell("am", "start", "-W", "-n", ACTIVITY)
            (folder / "launch.txt").write_text(result)
            fields = dict(line.split(": ", 1) for line in result.splitlines() if ": " in line)
            if (fields.get("Status") != "ok" or fields.get("Activity") != ACTIVITY
                    or fields.get("LaunchState", "COLD") != "COLD"
                    or int(fields.get("TotalTime", -1)) < 0):
                raise SystemExit(result)
            times.append(int(fields["TotalTime"]))
            print(index, times[-1], "ms", flush=True)
            time.sleep(3)
            snapshot(folder, "after")
            continue

        input(f"Run {index}: position Texto Device Test and press Enter to start recording. ")
        if not any(PACKAGE + "/" in line for line in shell("dumpsys", "window").splitlines()
                   if "mCurrentFocus" in line):
            raise SystemExit("Bring Texto Device Test to the foreground.")
        snapshot(folder, "before")
        (folder / "display.txt").write_text("\n".join(
            line for line in shell("dumpsys", "display").splitlines()
            if "refreshRate" in line or "mActiveMode" in line))
        shell("dumpsys", "gfxinfo", PACKAGE, "reset")
        print(f"Recording for {args.seconds} s. Perform the gesture now.", flush=True)
        if api >= 29:
            remote = "/data/misc/perfetto-traces/texto-" + uuid.uuid4().hex + ".perfetto-trace"
            config = trace_config(api, args.seconds)
            (folder / "config.pbtxt").write_text(config)
            target = folder / "frames.perfetto-trace"
            adb("shell", "perfetto", "--txt", "-c", "-", "-o", remote, data=config.encode())
            adb("pull", remote, str(target))
            if target.stat().st_size == 0:
                raise SystemExit("Empty trace")
            shell("rm", remote)
        else:
            time.sleep(args.seconds)
        raw = shell("dumpsys", "gfxinfo", PACKAGE, "framestats")
        (folder / "frames.txt").write_text(raw)
        summary = frame_summary(raw)
        (folder / "app-frames.json").write_text(json.dumps(summary, indent=2))
        print(summary if summary["frames"] else "No usable frames. Repeat with visible movement.")
        snapshot(folder, "after")
    if times:
        summary = {"totalTimeMs": times, "medianMs": statistics.median(times)}
        (out / "summary.json").write_text(json.dumps(summary, indent=2))
        print(summary)


if __name__ == "__main__":
    main()
